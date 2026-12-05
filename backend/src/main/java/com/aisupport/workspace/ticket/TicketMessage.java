package com.aisupport.workspace.ticket;

import com.aisupport.workspace.common.BaseEntity;
import com.aisupport.workspace.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.Objects;
import org.hibernate.annotations.Immutable;

/** One entry in a ticket's thread. Messages are never edited after they are written. */
@Entity
@Table(name = "ticket_messages")
@Immutable
public class TicketMessage extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ticket_id", nullable = false)
    private Ticket ticket;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MessageType type;

    /** Null for CUSTOMER messages. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_user_id")
    private User author;

    @Column(nullable = false, columnDefinition = "text")
    private String body;

    /** The approved draft behind an AGENT_REPLY. A plain ID until the ai_drafts entity exists (task 6.7). */
    @Column(name = "draft_id")
    private Long draftId;

    protected TicketMessage() {
        // for JPA
    }

    private TicketMessage(Ticket ticket, MessageType type, User author, String body, Long draftId) {
        this.ticket = Objects.requireNonNull(ticket, "ticket");
        this.type = Objects.requireNonNull(type, "type");
        this.author = author;
        this.body = Objects.requireNonNull(body, "body");
        this.draftId = draftId;
    }

    /** A message from the customer, entered by an agent (decision D-4). */
    public static TicketMessage fromCustomer(Ticket ticket, String body) {
        return new TicketMessage(ticket, MessageType.CUSTOMER, null, body, null);
    }

    public static TicketMessage internalNote(Ticket ticket, User author, String body) {
        return new TicketMessage(ticket, MessageType.INTERNAL_NOTE, Objects.requireNonNull(author, "author"), body, null);
    }

    /** Only the draft-approval workflow may call this (FR-APR-2, FR-APR-4). */
    public static TicketMessage approvedReply(Ticket ticket, User approver, String body, Long draftId) {
        return new TicketMessage(ticket, MessageType.AGENT_REPLY, Objects.requireNonNull(approver, "approver"), body, draftId);
    }

    public Ticket getTicket() {
        return ticket;
    }

    public MessageType getType() {
        return type;
    }

    public User getAuthor() {
        return author;
    }

    public String getBody() {
        return body;
    }

    public Long getDraftId() {
        return draftId;
    }
}
