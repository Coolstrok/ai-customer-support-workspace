package com.aisupport.workspace.ticket;

import com.aisupport.workspace.common.LikePatterns;
import com.aisupport.workspace.security.AuthenticatedUser;
import jakarta.persistence.criteria.Path;
import org.springframework.data.jpa.domain.Specification;

/**
 * Query building blocks for the ticket list (FR-TKT-5). {@link #accessibleBy} applies the access rule of
 * {@link TicketAccessPolicy} in SQL, so an agent's list, its count and its pages never include other agents'
 * tickets (FR-TKT-9).
 */
final class TicketSpecifications {

    private TicketSpecifications() {
    }

    static Specification<Ticket> accessibleBy(AuthenticatedUser user) {
        return (root, query, cb) -> {
            if (user.isAdmin()) {
                return cb.conjunction();
            }
            Path<Object> assignee = root.get("assignedTo");
            return cb.or(cb.isNull(assignee), cb.equal(assignee.get("id"), user.id()));
        };
    }

    static Specification<Ticket> hasStatus(TicketStatus status) {
        return (root, query, cb) -> status == null ? cb.conjunction() : cb.equal(root.get("status"), status);
    }

    static Specification<Ticket> hasPriority(TicketPriority priority) {
        return (root, query, cb) -> priority == null ? cb.conjunction() : cb.equal(root.get("priority"), priority);
    }

    static Specification<Ticket> hasCategory(TicketCategory category) {
        return (root, query, cb) -> category == null ? cb.conjunction() : cb.equal(root.get("category"), category);
    }

    static Specification<Ticket> forCustomer(Long customerId) {
        return (root, query, cb) -> customerId == null
                ? cb.conjunction()
                : cb.equal(root.get("customer").get("id"), customerId);
    }

    static Specification<Ticket> assignee(AssigneeFilter filter) {
        return (root, query, cb) -> switch (filter) {
            case null -> cb.conjunction();
            case AssigneeFilter.Unassigned u -> cb.isNull(root.get("assignedTo"));
            case AssigneeFilter.User u -> cb.equal(root.get("assignedTo").get("id"), u.id());
        };
    }

    /** Free text over the subject and the customer's name and email. */
    static Specification<Ticket> matches(String text) {
        String pattern = LikePatterns.contains(text);
        return (root, query, cb) -> {
            if (pattern == null) {
                return cb.conjunction();
            }
            Path<Object> customer = root.get("customer");
            return cb.or(
                    cb.like(cb.lower(root.get("subject")), pattern, LikePatterns.ESCAPE),
                    cb.like(cb.lower(customer.get("name")), pattern, LikePatterns.ESCAPE),
                    cb.like(customer.get("email"), pattern, LikePatterns.ESCAPE));
        };
    }
}
