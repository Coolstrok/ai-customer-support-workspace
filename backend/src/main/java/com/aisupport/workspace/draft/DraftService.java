package com.aisupport.workspace.draft;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import com.aisupport.workspace.ai.AiCallException;
import com.aisupport.workspace.ai.AnswerContext;
import com.aisupport.workspace.ai.AnswerGuardrails;
import com.aisupport.workspace.ai.EmbeddingFailedException;
import com.aisupport.workspace.ai.GeneratedAnswer;
import com.aisupport.workspace.ai.GenerationService;
import com.aisupport.workspace.ai.StructuredReply;
import com.aisupport.workspace.audit.ActorType;
import com.aisupport.workspace.audit.AuditAction;
import com.aisupport.workspace.audit.AuditService;
import com.aisupport.workspace.common.error.ConflictException;
import com.aisupport.workspace.common.error.ResourceNotFoundException;
import com.aisupport.workspace.common.error.UpstreamFailureException;
import com.aisupport.workspace.config.RagProperties;
import com.aisupport.workspace.knowledge.ChunkMatch;
import com.aisupport.workspace.knowledge.RetrievalService;
import com.aisupport.workspace.security.AuthenticatedUser;
import com.aisupport.workspace.ticket.MessageType;
import com.aisupport.workspace.ticket.Ticket;
import com.aisupport.workspace.ticket.TicketAccessPolicy;
import com.aisupport.workspace.ticket.TicketMessage;
import com.aisupport.workspace.ticket.TicketMessageRepository;
import com.aisupport.workspace.ticket.TicketRepository;
import com.aisupport.workspace.ticket.TicketStatus;
import com.aisupport.workspace.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Draft generation (task 6.11, ARCHITECTURE.md §7.4). Three steps, so no database transaction or row lock is held
 * while waiting for the AI provider:
 * <ol>
 *   <li>read the ticket (access check, not resolved or closed) and its latest customer message;</li>
 *   <li>outside any transaction: retrieve context, and ask the model only if something relevant was found
 *       (the retrieval gate), then apply the guardrails;</li>
 *   <li>in one transaction, with the ticket row locked: supersede the open draft, store the new one with its
 *       citation snapshots, escalate on insufficient context, and audit.</li>
 * </ol>
 * A failed AI step stores a {@code FAILED} draft (the previous open draft stays usable) and answers 502/503
 * (task 6.12). Nothing else changes, so a failure never leaves ticket data half-updated (FR-RAG-7).
 */
@Service
public class DraftService {

    private static final Logger log = LoggerFactory.getLogger(DraftService.class);
    private static final String ENTITY = "DRAFT";
    private static final Set<DraftStatus> OPEN = EnumSet.of(DraftStatus.DRAFT, DraftStatus.INSUFFICIENT_CONTEXT);

    private final TicketRepository tickets;
    private final TicketMessageRepository messages;
    private final TicketAccessPolicy accessPolicy;
    private final AiDraftRepository drafts;
    private final UserRepository users;
    private final RetrievalService retrieval;
    private final GenerationService generation;
    private final AuditService audit;
    private final RagProperties rag;
    private final TransactionTemplate readOnly;
    private final TransactionTemplate readWrite;

    public DraftService(TicketRepository tickets, TicketMessageRepository messages, TicketAccessPolicy accessPolicy,
                        AiDraftRepository drafts, UserRepository users, RetrievalService retrieval,
                        GenerationService generation, AuditService audit, RagProperties rag,
                        PlatformTransactionManager transactionManager) {
        this.tickets = tickets;
        this.messages = messages;
        this.accessPolicy = accessPolicy;
        this.drafts = drafts;
        this.users = users;
        this.retrieval = retrieval;
        this.generation = generation;
        this.audit = audit;
        this.rag = rag;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.readWrite = new TransactionTemplate(transactionManager);
    }

    /**
     * @throws UpstreamFailureException after storing a FAILED draft, if retrieval or the model failed
     */
    public DraftResponse generate(Long ticketId, AuthenticatedUser caller) {
        Input input = readOnly.execute(status -> {
            Ticket ticket = accessPolicy.requireAccessible(tickets.findWithDetailsById(ticketId), ticketId, caller);
            requireDraftable(ticket);
            String latest = messages.findFirstByTicketIdAndTypeOrderByCreatedAtDescIdDesc(ticketId, MessageType.CUSTOMER)
                    .map(TicketMessage::getBody).orElse(null);
            return new Input(ticket.getCustomer().getName(), ticket.getSubject(), latest);
        });
        Outcome outcome = produce(input);
        DraftResponse saved = readWrite.execute(status -> save(ticketId, caller, outcome));
        if (outcome.kind == Kind.FAILED) {
            throw new UpstreamFailureException(outcome.temporary, outcome.error + ". The failed attempt was saved as "
                    + "draft " + saved.id() + "; you can try again.", Map.of("draftId", saved.id()));
        }
        return saved;
    }

    @Transactional(readOnly = true)
    public List<DraftResponse> history(Long ticketId, AuthenticatedUser caller) {
        accessPolicy.requireAccessible(tickets.findWithDetailsById(ticketId), ticketId, caller);
        return drafts.findByTicketIdOrderByCreatedAtDescIdDesc(ticketId).stream().map(this::response).toList();
    }

    /** 404 for a draft of a ticket the caller cannot see, like the ticket itself. */
    @Transactional(readOnly = true)
    public DraftResponse get(Long draftId, AuthenticatedUser caller) {
        AiDraft draft = drafts.findWithDetailsById(draftId)
                .filter(d -> accessPolicy.canAccess(caller, d.getTicket()))
                .orElseThrow(() -> new ResourceNotFoundException("Draft", draftId));
        return response(draft);
    }

    // ---- step 2: AI, outside any transaction ----

    private Outcome produce(Input input) {
        long start = System.nanoTime();
        RetrievalService.Retrieval found;
        try {
            found = retrieval.retrieve(RetrievalService.ticketQuery(input.subject, input.latestMessage));
        } catch (EmbeddingFailedException e) {
            return Outcome.failed(null, "Knowledge-base search failed: " + e.getMessage(), true, elapsed(start));
        }
        List<ChunkMatch> relevant = found.relevant();
        if (relevant.isEmpty()) {
            return new Outcome(Kind.INSUFFICIENT, found, List.of(), null,
                    AnswerGuardrails.check(new GeneratedAnswer(null, List.of(), null, true), List.of(), 0),
                    null, false, elapsed(start));
        }
        List<AnswerContext> contexts = IntStream.range(0, relevant.size())
                .mapToObj(i -> new AnswerContext(AnswerContext.label(i), relevant.get(i).documentTitle(),
                        relevant.get(i).pageNumber(), relevant.get(i).content()))
                .toList();
        StructuredReply<GeneratedAnswer> reply;
        try {
            reply = generation.generate(input.customerName, input.subject, input.latestMessage, contexts);
        } catch (AiCallException e) {
            log.warn("Draft generation failed ({}): {}", e.kind(), e.getMessage());
            return Outcome.failed(found, e.getMessage(), e.kind().isTemporary(), elapsed(start));
        }
        AnswerGuardrails.Checked checked = AnswerGuardrails.check(reply.value(),
                contexts.stream().map(AnswerContext::label).toList(), rag.minAnswerConfidence());
        return new Outcome(checked.insufficientContext() ? Kind.INSUFFICIENT : Kind.GROUNDED, found, relevant, reply,
                checked, null, false, elapsed(start));
    }

    // ---- step 3: store, in one transaction ----

    private DraftResponse save(Long ticketId, AuthenticatedUser caller, Outcome outcome) {
        Ticket ticket = accessPolicy.requireAccessible(tickets.findForUpdate(ticketId), ticketId, caller);
        var requester = users.getReferenceById(caller.id());
        Double top = outcome.retrieval == null ? null : outcome.retrieval.topSimilarity();

        if (outcome.kind == Kind.FAILED) {
            AiDraft failed = drafts.save(AiDraft.failed(ticket, requester, outcome.error, top,
                    GenerationService.PROMPT_VERSION, outcome.latencyMs));
            audit.record(AuditAction.DRAFT_GENERATION_FAILED, ENTITY, failed.getId(),
                    Map.of("ticketId", ticketId, "error", outcome.error));
            return response(failed);
        }

        requireDraftable(ticket);  // it may have been resolved while the model was writing
        Long superseded = drafts.findByTicketIdAndStatusIn(ticketId, OPEN).map(open -> {
            open.supersede();
            return open.getId();
        }).orElse(null);
        drafts.flush();  // Hibernate inserts before it updates; the open-draft index must see the old one closed

        AnswerGuardrails.Checked checked = outcome.checked;
        String model = outcome.reply == null ? null : outcome.reply.model();
        String promptVersion = outcome.reply == null ? null : GenerationService.PROMPT_VERSION;
        AiDraft draft;
        if (outcome.kind == Kind.GROUNDED) {
            draft = AiDraft.grounded(ticket, requester, checked.text(), checked.confidence(), top, model, promptVersion,
                    outcome.latencyMs);
            for (int index : checked.citedIndexes()) {
                ChunkMatch match = outcome.relevant.get(index);
                draft.addCitation(new DraftCitation(match.chunkId(), match.documentId(), match.documentTitle(),
                        match.chunkIndex(), match.pageNumber(), match.content(), match.similarity()));
            }
        } else {
            draft = AiDraft.insufficientContext(ticket, requester, checked.text(), checked.confidence(), top, model,
                    promptVersion, outcome.latencyMs);
        }
        drafts.save(draft);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("ticketId", ticketId);
        details.put("status", draft.getStatus().name());
        details.put("citations", draft.getCitations().size());
        details.put("modelCalled", outcome.reply != null);
        if (checked.droppedCitations() > 0) {
            details.put("droppedCitations", checked.droppedCitations());
        }
        if (superseded != null) {
            details.put("supersededDraftId", superseded);
        }
        audit.record(AuditAction.DRAFT_GENERATED, ENTITY, draft.getId(), details);

        if (outcome.kind == Kind.INSUFFICIENT && ticket.getStatus().canTransitionTo(TicketStatus.ESCALATED)) {
            TicketStatus from = ticket.getStatus();
            String reason = "Automatic: the knowledge base has no reliable answer (draft " + draft.getId() + ")";
            ticket.escalate(reason);
            audit.recordAs(ActorType.SYSTEM, null, AuditAction.TICKET_ESCALATED, "TICKET", ticketId,
                    Map.of("from", from.name(), "reason", reason));
        }
        drafts.flush();
        return response(draft);
    }

    private static void requireDraftable(Ticket ticket) {
        if (!ticket.getStatus().isOpen()) {
            throw new ConflictException("Drafts cannot be generated for a " + ticket.getStatus() + " ticket");
        }
    }

    private DraftResponse response(AiDraft draft) {
        return DraftResponse.from(draft, rag.minAnswerConfidence());
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }

    private record Input(String customerName, String subject, String latestMessage) {
    }

    private enum Kind { GROUNDED, INSUFFICIENT, FAILED }

    private record Outcome(Kind kind, RetrievalService.Retrieval retrieval, List<ChunkMatch> relevant,
                           StructuredReply<GeneratedAnswer> reply, AnswerGuardrails.Checked checked, String error,
                           boolean temporary, long latencyMs) {

        static Outcome failed(RetrievalService.Retrieval retrieval, String error, boolean temporary, long latencyMs) {
            return new Outcome(Kind.FAILED, retrieval, List.of(), null, null, error, temporary, latencyMs);
        }
    }
}
