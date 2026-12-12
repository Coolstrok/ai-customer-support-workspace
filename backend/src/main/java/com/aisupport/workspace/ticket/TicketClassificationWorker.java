package com.aisupport.workspace.ticket;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;

import com.aisupport.workspace.ai.AiCallException;
import com.aisupport.workspace.ai.ClassificationResult;
import com.aisupport.workspace.ai.ClassificationService;
import com.aisupport.workspace.ai.StructuredReply;
import com.aisupport.workspace.audit.ActorType;
import com.aisupport.workspace.audit.AuditAction;
import com.aisupport.workspace.audit.AuditService;
import com.aisupport.workspace.config.AiProperties;
import com.aisupport.workspace.config.AsyncConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Classifies a ticket in the background and applies the outcome (task 6.3):
 * <ol>
 *   <li>reads the subject and the customer's first message, then calls the model <em>outside</em> any
 *       transaction, so a slow provider never holds a database connection;</li>
 *   <li>in one short transaction, on a freshly loaded ticket: stores the AI suggestion (an agent's override wins,
 *       FR-CLS-5), auto-assigns an unassigned ticket (FR-ASG-1), and escalates it if its priority is URGENT or the
 *       confidence is below the threshold (FR-ASG-2), with audit entries for each (FR-ASG-3);</li>
 *   <li>if an agent changed the ticket in the meantime, the commit hits the optimistic lock; the transaction is
 *       then repeated on the new state, so the agent's change is kept and nothing is lost.</li>
 * </ol>
 * A failed classification keeps the defaults (FR-CLS-2) but still assigns the ticket, so it gets an owner.
 * Ticket creation never depends on any of this: it has already committed.
 */
@Component
public class TicketClassificationWorker {

    static final int MAX_APPLY_ATTEMPTS = 3;
    private static final String ENTITY = "TICKET";
    private static final Logger log = LoggerFactory.getLogger(TicketClassificationWorker.class);

    private final TicketRepository tickets;
    private final TicketMessageRepository messages;
    private final ClassificationService classifier;
    private final AssignmentService assignmentService;
    private final AuditService auditService;
    private final TransactionTemplate transaction;
    private final AiProperties properties;

    public TicketClassificationWorker(TicketRepository tickets, TicketMessageRepository messages,
                                      ClassificationService classifier, AssignmentService assignmentService,
                                      AuditService auditService, TransactionTemplate transaction,
                                      AiProperties properties) {
        this.tickets = tickets;
        this.messages = messages;
        this.classifier = classifier;
        this.assignmentService = assignmentService;
        this.auditService = auditService;
        this.transaction = transaction;
        this.properties = properties;
    }

    @Async(AsyncConfig.AI_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRequested(ClassificationRequestedEvent event) {
        if (properties.classification().enabled()) {
            classify(event.ticketId());
        }
    }

    /** Runs on an AI thread. Public so tests can run it synchronously. */
    public void classify(long ticketId) {
        String[] input = transaction.execute(status -> tickets.findById(ticketId)
                .map(ticket -> new String[] {ticket.getSubject(), messages
                        .findFirstByTicketIdAndTypeOrderByCreatedAtAscIdAsc(ticketId, MessageType.CUSTOMER)
                        .map(TicketMessage::getBody).orElse("")})
                .orElse(null));
        if (input == null) {
            return;
        }
        StructuredReply<ClassificationResult> reply;
        String failure;
        try {
            reply = classifier.classify(input[0], input[1]);
            failure = null;
        } catch (AiCallException e) {
            reply = null;
            failure = e.getMessage();
            log.warn("Classification of ticket {} failed: {}", ticketId, failure);
        }
        StructuredReply<ClassificationResult> outcome = reply;
        String error = failure;
        for (int attempt = 1; ; attempt++) {
            try {
                transaction.executeWithoutResult(status -> apply(ticketId, outcome, error));
                return;
            } catch (OptimisticLockingFailureException e) {
                if (attempt >= MAX_APPLY_ATTEMPTS) {
                    log.warn("Ticket {} kept changing; classification not applied after {} attempts", ticketId, attempt);
                    return;
                }
                log.info("Ticket {} changed while it was classified; applying again", ticketId);
            }
        }
    }

    private void apply(long ticketId, StructuredReply<ClassificationResult> reply, String error) {
        Ticket ticket = tickets.findById(ticketId).orElse(null);
        if (ticket == null) {
            return;
        }
        boolean appliedAiValues = false;
        if (reply != null) {
            ClassificationResult result = reply.value();
            BigDecimal confidence = BigDecimal.valueOf(result.confidence()).setScale(3, RoundingMode.HALF_UP);
            appliedAiValues = ticket.applyAiClassification(result.category(), result.priority(), confidence,
                    result.rationale(), ClassificationService.PROMPT_VERSION);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("category", result.category().name());
            details.put("priority", result.priority().name());
            details.put("confidence", confidence);
            details.put("applied", appliedAiValues);
            details.put("model", reply.model());
            details.put("latencyMs", reply.latencyMs());
            auditService.recordAs(ActorType.AI, null, AuditAction.TICKET_CLASSIFIED, ENTITY, ticketId, details);
        } else {
            ticket.markClassificationFailed();
            auditService.recordAs(ActorType.SYSTEM, null, AuditAction.TICKET_CLASSIFICATION_FAILED, ENTITY, ticketId,
                    Map.of("error", error));
        }
        assignmentService.autoAssign(ticket);
        String reason = escalationReason(ticket, reply, appliedAiValues);
        if (reason != null && ticket.getStatus().canTransitionTo(TicketStatus.ESCALATED)) {
            TicketStatus from = ticket.getStatus();
            ticket.escalate(reason);
            auditService.recordAs(ActorType.SYSTEM, null, AuditAction.TICKET_ESCALATED, ENTITY, ticketId,
                    Map.of("from", from.name(), "reason", reason));
        }
        tickets.flush();  // a concurrent change surfaces here, inside the retry loop
    }

    /** FR-ASG-2, on the effective values: an agent's override to a lower priority prevents escalation. */
    private String escalationReason(Ticket ticket, StructuredReply<ClassificationResult> reply, boolean appliedAiValues) {
        if (ticket.getPriority() == TicketPriority.URGENT) {
            return "Automatic: URGENT priority";
        }
        double threshold = properties.classification().minConfidence();
        if (appliedAiValues && reply.value().confidence() < threshold) {
            return String.format(java.util.Locale.ROOT, "Automatic: classification confidence %.2f is below %.2f",
                    reply.value().confidence(), threshold);
        }
        return null;
    }
}
