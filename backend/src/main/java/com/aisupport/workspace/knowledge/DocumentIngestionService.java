package com.aisupport.workspace.knowledge;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.aisupport.workspace.ai.EmbeddingFailedException;
import com.aisupport.workspace.ai.EmbeddingService;
import com.aisupport.workspace.audit.ActorType;
import com.aisupport.workspace.audit.AuditAction;
import com.aisupport.workspace.audit.AuditService;
import com.aisupport.workspace.config.AsyncConfig;
import com.aisupport.workspace.config.KnowledgeProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The async half of ingestion (task 5.8): embeds a document's stored chunks in batches, then marks it
 * {@code READY}, or {@code FAILED} with a safe error message. Every outcome is audited as {@code SYSTEM}.
 *
 * <ul>
 *   <li>Starts only after the upload's transaction commits, so it never sees uncommitted rows.</li>
 *   <li>Each batch is saved as soon as it is embedded, so a reprocess after a rate-limit failure resumes where
 *       it stopped instead of paying for the same vectors again.</li>
 *   <li>A document is claimed under a row lock ({@code UPLOADED → PROCESSING}), so it is never processed twice.</li>
 *   <li>At startup, documents left {@code PROCESSING} by a restart, and any still {@code UPLOADED}, are queued
 *       again. Render's free tier restarts instances, so this is a real case, not a theoretical one.</li>
 *   <li>A document deleted while it is processed simply stops: its chunks are gone, so nothing is updated.</li>
 * </ul>
 */
@Service
public class DocumentIngestionService {

    static final String ENTITY = "KNOWLEDGE_DOCUMENT";
    static final String UNEXPECTED_ERROR = "Unexpected error while processing the document";

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestionService.class);

    private final KnowledgeDocumentRepository documents;
    private final ChunkStore chunkStore;
    private final EmbeddingService embeddingService;
    private final AuditService auditService;
    private final TransactionTemplate transaction;
    private final KnowledgeProperties properties;
    private final TaskExecutor executor;

    public DocumentIngestionService(KnowledgeDocumentRepository documents, ChunkStore chunkStore,
                                    EmbeddingService embeddingService, AuditService auditService,
                                    TransactionTemplate transaction, KnowledgeProperties properties,
                                    @Qualifier(AsyncConfig.INGESTION_EXECUTOR) TaskExecutor executor) {
        this.documents = documents;
        this.chunkStore = chunkStore;
        this.embeddingService = embeddingService;
        this.auditService = auditService;
        this.transaction = transaction;
        this.properties = properties;
        this.executor = executor;
    }

    @Async(AsyncConfig.INGESTION_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onQueued(DocumentQueuedEvent event) {
        ingest(event.documentId());
    }

    @EventListener(ApplicationReadyEvent.class)
    public void resumeInterrupted() {
        List<Long> ids = transaction.execute(status -> {
            documents.findIdsByStatusIn(List.of(DocumentStatus.PROCESSING)).forEach(id ->
                    documents.findForUpdate(id).ifPresent(KnowledgeDocument::requeue));
            return documents.findIdsByStatusIn(List.of(DocumentStatus.UPLOADED));
        });
        if (ids != null && !ids.isEmpty()) {
            log.info("Queuing {} knowledge document(s) that were not finished before the restart", ids.size());
            ids.forEach(id -> executor.execute(() -> ingest(id)));
        }
    }

    /** Runs on the ingestion thread. Public so tests can run it synchronously. */
    public void ingest(long documentId) {
        Integer chunkCount = transaction.execute(status -> documents.findForUpdate(documentId)
                .filter(document -> document.getStatus() == DocumentStatus.UPLOADED)
                .map(document -> {
                    document.startProcessing();
                    return document.getChunkCount();
                })
                .orElse(null));
        if (chunkCount == null) {
            return;  // deleted, or already taken by another run
        }
        try {
            embedPendingChunks(documentId, chunkCount);
            int embedded = chunkStore.countEmbedded(documentId);
            if (embedded < chunkCount) {
                throw new IllegalStateException("Only " + embedded + " of " + chunkCount + " chunks were embedded");
            }
            finish(documentId, document -> {
                document.markReady(embeddingService.modelName());
                auditService.recordAs(ActorType.SYSTEM, null, AuditAction.DOCUMENT_READY, ENTITY, documentId,
                        Map.of("chunks", chunkCount, "embeddingModel", embeddingService.modelName()));
            });
            log.info("Knowledge document {} is READY ({} chunks)", documentId, chunkCount);
        } catch (RuntimeException e) {
            String message = e instanceof EmbeddingFailedException ? e.getMessage() : UNEXPECTED_ERROR;
            if (e instanceof EmbeddingFailedException) {
                log.warn("Knowledge document {} FAILED: {}", documentId, message);
            } else {
                log.error("Knowledge document {} FAILED unexpectedly", documentId, e);
            }
            finish(documentId, document -> {
                document.markFailed(message);
                auditService.recordAs(ActorType.SYSTEM, null, AuditAction.DOCUMENT_FAILED, ENTITY, documentId,
                        Map.of("error", message));
            });
        }
    }

    private void embedPendingChunks(long documentId, int chunkCount) {
        int batchSize = properties.embeddingBatchSize();
        // A bound on the loop, so a batch whose update somehow matched no rows can never spin forever.
        int maxBatches = chunkCount / batchSize + 2;
        for (int batch = 0; batch < maxBatches; batch++) {
            List<StoredChunk> pending = chunkStore.findUnembedded(documentId, batchSize);
            if (pending.isEmpty()) {
                return;
            }
            List<float[]> vectors = embeddingService.embedDocuments(pending.stream().map(StoredChunk::content).toList());
            chunkStore.saveEmbeddings(pending, vectors);
        }
    }

    /** Applies the final state if the document still exists and is still this run's. */
    private void finish(long documentId, Consumer<KnowledgeDocument> action) {
        transaction.executeWithoutResult(status -> documents.findForUpdate(documentId)
                .filter(document -> document.getStatus() == DocumentStatus.PROCESSING)
                .ifPresent(action));
    }
}
