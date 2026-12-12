package com.aisupport.workspace.draft;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.aisupport.workspace.common.UpdatableEntity;
import com.aisupport.workspace.common.error.InvalidStateTransitionException;
import com.aisupport.workspace.ticket.Ticket;
import com.aisupport.workspace.user.User;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * An AI reply draft (DATABASE.md, ai_drafts). {@code aiOriginalContent} is what the model produced and never
 * changes after creation; the approval workflow (Phase 7) works on {@code finalContent}.
 */
@Entity
@Table(name = "ai_drafts")
public class AiDraft extends UpdatableEntity {

    static final int MAX_ERROR_LENGTH = 1000;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ticket_id", nullable = false, updatable = false)
    private Ticket ticket;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private DraftStatus status;

    @Column(name = "ai_original_content", updatable = false)
    private String aiOriginalContent;

    @Column(name = "final_content")
    private String finalContent;

    @Column(nullable = false)
    private boolean edited;

    @Column(name = "human_authored", nullable = false)
    private boolean humanAuthored;

    @Column(precision = 4, scale = 3, updatable = false)
    private BigDecimal confidence;

    @Column(name = "retrieval_top_similarity", precision = 4, scale = 3, updatable = false)
    private BigDecimal retrievalTopSimilarity;

    @Column(name = "model_name", length = 100, updatable = false)
    private String modelName;

    @Column(name = "prompt_version", length = 30, updatable = false)
    private String promptVersion;

    @Column(name = "latency_ms", updatable = false)
    private Integer latencyMs;

    @Column(name = "error_message", length = MAX_ERROR_LENGTH, updatable = false)
    private String errorMessage;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "requested_by_id", nullable = false, updatable = false)
    private User requestedBy;

    @OneToMany(mappedBy = "draft", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("citationRank")
    private List<DraftCitation> citations = new ArrayList<>();

    @Version
    private long version;

    protected AiDraft() {
    }

    private AiDraft(Ticket ticket, DraftStatus status, User requestedBy, String content, BigDecimal topSimilarity,
                    String modelName, String promptVersion, long latencyMs) {
        this.ticket = Objects.requireNonNull(ticket, "ticket");
        this.status = status;
        this.requestedBy = Objects.requireNonNull(requestedBy, "requestedBy");
        this.aiOriginalContent = content;
        this.retrievalTopSimilarity = topSimilarity;
        this.modelName = modelName;
        this.promptVersion = promptVersion;
        this.latencyMs = (int) Math.min(Integer.MAX_VALUE, Math.max(0, latencyMs));
    }

    /** A grounded answer with at least one citation (add them with {@link #addCitation}). */
    public static AiDraft grounded(Ticket ticket, User requestedBy, String content, Double confidence,
                                   Double topSimilarity, String modelName, String promptVersion, long latencyMs) {
        AiDraft draft = new AiDraft(ticket, DraftStatus.DRAFT, requestedBy, content, score(topSimilarity), modelName,
                promptVersion, latencyMs);
        draft.confidence = score(confidence);
        return draft;
    }

    /**
     * No reliable answer (FR-RAG-2). {@code modelName} and {@code promptVersion} are {@code null} when retrieval
     * found nothing relevant and the model was never asked.
     */
    public static AiDraft insufficientContext(Ticket ticket, User requestedBy, String message, Double confidence,
                                              Double topSimilarity, String modelName, String promptVersion,
                                              long latencyMs) {
        AiDraft draft = new AiDraft(ticket, DraftStatus.INSUFFICIENT_CONTEXT, requestedBy, message,
                score(topSimilarity), modelName, promptVersion, latencyMs);
        draft.confidence = score(confidence);
        return draft;
    }

    /** The AI step failed (FR-RAG-7); {@code error} is our own wording, safe to show. */
    public static AiDraft failed(Ticket ticket, User requestedBy, String error, Double topSimilarity,
                                 String promptVersion, long latencyMs) {
        AiDraft draft = new AiDraft(ticket, DraftStatus.FAILED, requestedBy, null, score(topSimilarity), null,
                promptVersion, latencyMs);
        draft.errorMessage = error.length() > MAX_ERROR_LENGTH ? error.substring(0, MAX_ERROR_LENGTH) : error;
        return draft;
    }

    public void addCitation(DraftCitation citation) {
        citation.attachTo(this, citations.size() + 1);
        citations.add(citation);
    }

    /** A newer draft replaces this open one (FR-APR-5). */
    public void supersede() {
        if (!status.isOpen()) {
            throw new InvalidStateTransitionException("A " + status + " draft cannot be superseded");
        }
        status = DraftStatus.SUPERSEDED;
    }

    /** NUMERIC(4,3), clamped to the column's checked range. */
    static BigDecimal score(Double value) {
        if (value == null || value.isNaN()) {
            return null;
        }
        return BigDecimal.valueOf(Math.max(-1, Math.min(1, value))).setScale(3, RoundingMode.HALF_UP);
    }

    public Ticket getTicket() {
        return ticket;
    }

    public DraftStatus getStatus() {
        return status;
    }

    public String getAiOriginalContent() {
        return aiOriginalContent;
    }

    public String getFinalContent() {
        return finalContent;
    }

    public boolean isEdited() {
        return edited;
    }

    public boolean isHumanAuthored() {
        return humanAuthored;
    }

    public BigDecimal getConfidence() {
        return confidence;
    }

    public BigDecimal getRetrievalTopSimilarity() {
        return retrievalTopSimilarity;
    }

    public String getModelName() {
        return modelName;
    }

    public String getPromptVersion() {
        return promptVersion;
    }

    public Integer getLatencyMs() {
        return latencyMs;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public User getRequestedBy() {
        return requestedBy;
    }

    public List<DraftCitation> getCitations() {
        return Collections.unmodifiableList(citations);
    }

    public long getVersion() {
        return version;
    }
}
