package com.aisupport.workspace.ticket;

import java.math.BigDecimal;
import java.time.Instant;

import com.aisupport.workspace.customer.Customer;
import com.aisupport.workspace.user.User;

/** A ticket as the API shows it (API_DOCUMENTATION.md, "TicketResponse"). Send {@code version} back with changes. */
public record TicketResponse(Long id, String subject, TicketStatus status, TicketPriority priority,
                             TicketCategory category, CustomerRef customer, UserRef assignee,
                             Classification classification, String escalationReason, Instant resolvedAt,
                             long version, Instant createdAt, Instant updatedAt) {

    public record CustomerRef(Long id, String name, String email) {
    }

    public record UserRef(Long id, String fullName) {

        static UserRef of(User user) {
            return user == null ? null : new UserRef(user.getId(), user.getFullName());
        }
    }

    public record Classification(ClassificationStatus status, TicketCategory aiCategory, TicketPriority aiPriority,
                                 BigDecimal confidence, String rationale, String promptVersion) {
    }

    public static TicketResponse from(Ticket ticket) {
        Customer customer = ticket.getCustomer();
        return new TicketResponse(ticket.getId(), ticket.getSubject(), ticket.getStatus(), ticket.getPriority(),
                ticket.getCategory(),
                new CustomerRef(customer.getId(), customer.getName(), customer.getEmail()),
                UserRef.of(ticket.getAssignedTo()),
                new Classification(ticket.getClassificationStatus(), ticket.getAiCategory(), ticket.getAiPriority(),
                        ticket.getAiConfidence(), ticket.getAiRationale(), ticket.getClassificationPromptVersion()),
                ticket.getEscalationReason(), ticket.getResolvedAt(), ticket.getVersion(),
                ticket.getCreatedAt(), ticket.getUpdatedAt());
    }
}
