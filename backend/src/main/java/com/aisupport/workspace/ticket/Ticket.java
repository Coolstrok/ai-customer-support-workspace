package com.aisupport.workspace.ticket;

import com.aisupport.workspace.common.UpdatableEntity;
import com.aisupport.workspace.common.error.InvalidStateTransitionException;
import com.aisupport.workspace.customer.Customer;
import com.aisupport.workspace.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * A support ticket. Business rules (allowed status transitions, access policy, assignment, classification
 * handling) live in the ticket services added in Phase 4 and 6; this entity only holds state.
 */
@Entity
@Table(name = "tickets")
public class Ticket extends UpdatableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(nullable = false, length = 200)
    private String subject;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private TicketStatus status = TicketStatus.OPEN;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TicketPriority priority = TicketPriority.MEDIUM;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TicketCategory category = TicketCategory.GENERAL;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_to_id")
    private User assignedTo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by_id", nullable = false, updatable = false)
    private User createdBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "classification_status", nullable = false, length = 20)
    private ClassificationStatus classificationStatus = ClassificationStatus.PENDING;

    // The AI's original suggestion, kept after a manual override for evaluation (FR-CLS-3).
    @Enumerated(EnumType.STRING)
    @Column(name = "ai_category", length = 20)
    private TicketCategory aiCategory;

    @Enumerated(EnumType.STRING)
    @Column(name = "ai_priority", length = 10)
    private TicketPriority aiPriority;

    @Column(name = "ai_confidence", precision = 4, scale = 3)
    private BigDecimal aiConfidence;

    @Column(name = "ai_rationale", length = 500)
    private String aiRationale;

    @Column(name = "classification_prompt_version", length = 30)
    private String classificationPromptVersion;

    @Column(name = "escalation_reason", length = 300)
    private String escalationReason;

    /** Optimistic locking: a stale update fails, and the API returns 409 (FR-TKT-8). */
    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    protected Ticket() {
        // for JPA
    }

    public Ticket(Customer customer, String subject, User createdBy) {
        this.customer = Objects.requireNonNull(customer, "customer");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy");
    }

    /** Stores the AI classification suggestion without changing the effective category/priority. */
    public void recordAiSuggestion(TicketCategory category, TicketPriority priority, BigDecimal confidence,
                                   String rationale, String promptVersion) {
        this.aiCategory = category;
        this.aiPriority = priority;
        this.aiConfidence = confidence;
        this.aiRationale = rationale;
        this.classificationPromptVersion = promptVersion;
    }

    /**
     * Applies an AI classification (FR-CLS-1, -5): the suggestion is always stored, but an agent's earlier manual
     * override wins, so the effective category and priority change only when the ticket is not OVERRIDDEN.
     *
     * @return whether the AI values became the effective ones
     */
    public boolean applyAiClassification(TicketCategory category, TicketPriority priority, BigDecimal confidence,
                                         String rationale, String promptVersion) {
        recordAiSuggestion(category, priority, confidence, rationale, promptVersion);
        if (classificationStatus == ClassificationStatus.OVERRIDDEN) {
            return false;
        }
        this.category = category;
        this.priority = priority;
        this.classificationStatus = ClassificationStatus.COMPLETED;
        return true;
    }

    /** FR-CLS-2: the defaults stay. An override stays an override. */
    public void markClassificationFailed() {
        if (classificationStatus != ClassificationStatus.OVERRIDDEN) {
            classificationStatus = ClassificationStatus.FAILED;
        }
    }

    /** FR-CLS-3: the agent's values become effective; the AI suggestion is kept in the ai_* fields. */
    public void overrideClassification(TicketCategory category, TicketPriority priority) {
        this.category = Objects.requireNonNull(category, "category");
        this.priority = Objects.requireNonNull(priority, "priority");
        this.classificationStatus = ClassificationStatus.OVERRIDDEN;
    }

    /** FR-CLS-4: shows the run as pending again, unless an agent's override is in place. */
    public void requestClassification() {
        if (classificationStatus != ClassificationStatus.OVERRIDDEN) {
            classificationStatus = ClassificationStatus.PENDING;
        }
    }

    public Customer getCustomer() {
        return customer;
    }

    public String getSubject() {
        return subject;
    }

    public void setSubject(String subject) {
        this.subject = Objects.requireNonNull(subject, "subject");
    }

    public TicketStatus getStatus() {
        return status;
    }

    /** Raw setter. Callers must check the transition first (TicketStatus state machine, task 4.2). */
    /**
     * Moves the ticket along the state machine ({@link TicketStatus#canTransitionTo}). Sets {@code resolvedAt}
     * on resolution and clears it when a resolved ticket is reopened.
     *
     * @throws InvalidStateTransitionException if the transition is not allowed
     */
    public void changeStatus(TicketStatus target, Instant now) {
        Objects.requireNonNull(target, "status");
        if (!status.canTransitionTo(target)) {
            throw InvalidStateTransitionException.between(status, target);
        }
        if (target == TicketStatus.RESOLVED) {
            resolvedAt = now;
        } else if (target.isOpen()) {
            // Reopening clears the stamp; closing keeps it, so a closed ticket still says when it was resolved.
            resolvedAt = null;
        }
        status = target;
    }

    /** Escalates with a reason (FR-TKT-7). */
    public void escalate(String reason) {
        if (!status.canTransitionTo(TicketStatus.ESCALATED)) {
            throw InvalidStateTransitionException.between(status, TicketStatus.ESCALATED);
        }
        status = TicketStatus.ESCALATED;
        escalationReason = Objects.requireNonNull(reason, "reason");
    }

    public TicketPriority getPriority() {
        return priority;
    }

    public void setPriority(TicketPriority priority) {
        this.priority = Objects.requireNonNull(priority, "priority");
    }

    public TicketCategory getCategory() {
        return category;
    }

    public void setCategory(TicketCategory category) {
        this.category = Objects.requireNonNull(category, "category");
    }

    public User getAssignedTo() {
        return assignedTo;
    }

    public void setAssignedTo(User assignedTo) {
        this.assignedTo = assignedTo;
    }

    public User getCreatedBy() {
        return createdBy;
    }

    public ClassificationStatus getClassificationStatus() {
        return classificationStatus;
    }

    public void setClassificationStatus(ClassificationStatus classificationStatus) {
        this.classificationStatus = Objects.requireNonNull(classificationStatus, "classificationStatus");
    }

    public TicketCategory getAiCategory() {
        return aiCategory;
    }

    public TicketPriority getAiPriority() {
        return aiPriority;
    }

    public BigDecimal getAiConfidence() {
        return aiConfidence;
    }

    public String getAiRationale() {
        return aiRationale;
    }

    public String getClassificationPromptVersion() {
        return classificationPromptVersion;
    }

    public String getEscalationReason() {
        return escalationReason;
    }

    public long getVersion() {
        return version;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

}
