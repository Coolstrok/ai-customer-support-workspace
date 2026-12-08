package com.aisupport.workspace.ticket;

import java.util.Objects;
import java.util.Optional;

import com.aisupport.workspace.common.error.ResourceNotFoundException;
import com.aisupport.workspace.security.AuthenticatedUser;
import com.aisupport.workspace.user.User;
import org.springframework.stereotype.Component;

/**
 * Who may read and change a ticket (decision D-3, FR-TKT-9): an admin may access every ticket; an agent may
 * access tickets assigned to them and unassigned tickets. Messages and drafts inherit their ticket's access.
 *
 * <p>A ticket the caller may not access is reported exactly like a missing one (404, same message), so an
 * agent cannot discover that another agent's ticket exists. List queries apply the same rule in SQL
 * ({@link TicketSpecifications#accessibleBy}).
 */
@Component
public class TicketAccessPolicy {

    public boolean canAccess(AuthenticatedUser user, Ticket ticket) {
        if (user.isAdmin()) {
            return true;
        }
        User assignee = ticket.getAssignedTo();
        return assignee == null || Objects.equals(assignee.getId(), user.id());
    }

    /** @throws ResourceNotFoundException if the ticket is missing or the user may not access it */
    public Ticket requireAccessible(Optional<Ticket> ticket, Long ticketId, AuthenticatedUser user) {
        return ticket.filter(t -> canAccess(user, t))
                .orElseThrow(() -> new ResourceNotFoundException("Ticket", ticketId));
    }
}
