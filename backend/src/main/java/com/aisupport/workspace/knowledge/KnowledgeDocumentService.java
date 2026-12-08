package com.aisupport.workspace.knowledge;

import java.util.List;
import java.util.Map;

import com.aisupport.workspace.audit.AuditAction;
import com.aisupport.workspace.audit.AuditService;
import com.aisupport.workspace.common.LikePatterns;
import com.aisupport.workspace.common.error.ConflictException;
import com.aisupport.workspace.common.error.ResourceNotFoundException;
import com.aisupport.workspace.common.paging.PageResponse;
import com.aisupport.workspace.common.paging.SortAllowlist;
import com.aisupport.workspace.security.AuthenticatedUser;
import com.aisupport.workspace.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * Knowledge-document use cases (FR-KB-1..4).
 *
 * <p>An upload is validated, extracted and chunked <em>before</em> its transaction opens, so a large PDF never
 * holds a database connection while it is parsed, and a file with no usable text is refused at once (422)
 * instead of becoming a FAILED document. The transaction then stores the document and its chunks together and
 * queues the async embedding step ({@link DocumentIngestionService}).
 */
@Service
public class KnowledgeDocumentService {

    static final SortAllowlist SORTS = SortAllowlist.of(Sort.by(Sort.Direction.DESC, "createdAt"),
            "createdAt", "title", "status");
    private static final SortAllowlist CHUNK_PAGING = SortAllowlist.of(Sort.by("chunkIndex"), "chunkIndex");

    private final KnowledgeDocumentRepository documents;
    private final ChunkStore chunkStore;
    private final UploadValidator validator;
    private final TextExtractor extractor;
    private final Chunker chunker;
    private final UserRepository users;
    private final AuditService auditService;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;

    public KnowledgeDocumentService(KnowledgeDocumentRepository documents, ChunkStore chunkStore,
                                    UploadValidator validator, TextExtractor extractor, Chunker chunker,
                                    UserRepository users, AuditService auditService,
                                    ApplicationEventPublisher events, TransactionTemplate transaction) {
        this.documents = documents;
        this.chunkStore = chunkStore;
        this.validator = validator;
        this.extractor = extractor;
        this.chunker = chunker;
        this.users = users;
        this.auditService = auditService;
        this.events = events;
        this.transaction = transaction;
    }

    public DocumentResponse upload(String title, MultipartFile file, AuthenticatedUser caller) {
        ValidatedUpload upload = validator.validate(file);
        rejectDuplicate(upload.checksumSha256());
        List<ChunkDraft> chunks = chunker.split(extractor.extract(upload));
        return transaction.execute(status -> {
            KnowledgeDocument document = documents.saveAndFlush(new KnowledgeDocument(title.strip(),
                    upload.filename(), upload.type(), upload.size(), upload.checksumSha256(), chunks.size(),
                    users.getReferenceById(caller.id())));
            chunkStore.insert(document.getId(), chunks);
            auditService.record(AuditAction.DOCUMENT_UPLOADED, DocumentIngestionService.ENTITY, document.getId(),
                    Map.of("title", document.getTitle(), "filename", upload.filename(),
                            "sizeBytes", upload.size(), "chunks", chunks.size()));
            events.publishEvent(new DocumentQueuedEvent(document.getId()));
            return DocumentResponse.from(documents.findWithUploaderById(document.getId()).orElseThrow());
        });
    }

    @Transactional(readOnly = true)
    public PageResponse<DocumentResponse> list(DocumentStatus status, String query, Pageable pageable) {
        return PageResponse.from(documents.search(status, LikePatterns.contains(query), SORTS.sanitize(pageable)),
                DocumentResponse::from);
    }

    @Transactional(readOnly = true)
    public DocumentResponse get(Long id) {
        return DocumentResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<StoredChunk> chunks(Long id, Pageable pageable) {
        find(id);
        return PageResponse.from(chunkStore.findByDocument(id, CHUNK_PAGING.sanitize(pageable)));
    }

    /**
     * Queues a FAILED document again; its chunks are kept, so only the missing vectors are requested. An
     * {@code UPLOADED} one (queue was full, or a restart) is simply queued again.
     */
    @Transactional
    public DocumentResponse reprocess(Long id) {
        KnowledgeDocument document = documents.findForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Knowledge document", id));
        switch (document.getStatus()) {
            case FAILED -> document.requeue();
            case UPLOADED -> { }
            default -> throw new ConflictException("Only FAILED or UPLOADED documents can be reprocessed; this one is "
                    + document.getStatus());
        }
        auditService.record(AuditAction.DOCUMENT_REPROCESSED, DocumentIngestionService.ENTITY, id, Map.of());
        events.publishEvent(new DocumentQueuedEvent(id));
        documents.flush();
        return DocumentResponse.from(find(id));
    }

    /** Removes the document and, by cascade, its chunks (FR-KB-4). Allowed in any status. */
    @Transactional
    public void delete(Long id) {
        KnowledgeDocument document = documents.findForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Knowledge document", id));
        auditService.record(AuditAction.DOCUMENT_DELETED, DocumentIngestionService.ENTITY, id,
                Map.of("title", document.getTitle(), "status", document.getStatus().name()));
        documents.delete(document);
    }

    private KnowledgeDocument find(Long id) {
        return documents.findWithUploaderById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Knowledge document", id));
    }

    private void rejectDuplicate(String checksum) {
        if (documents.existsByChecksumSha256(checksum)) {
            throw new ConflictException("This file has already been uploaded");
        }
    }
}
