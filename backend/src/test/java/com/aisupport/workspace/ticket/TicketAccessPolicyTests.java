package com.aisupport.workspace.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;

import com.aisupport.workspace.common.error.ResourceNotFoundException;
import com.aisupport.workspace.customer.Customer;
import com.aisupport.workspace.security.AuthenticatedUser;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Decision D-3 / FR-TKT-9. */
class TicketAccessPolicyTests {

    private final TicketAccessPolicy policy = new TicketAccessPolicy();

    private static User user(long id, UserRole role) {
        User user = new User("u" + id + "@test.local", "hash", "User " + id, role);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    private static Ticket ticketAssignedTo(User assignee) {
        Ticket ticket = new Ticket(new Customer("Dana", "dana@example.com"), "Subject", user(99, UserRole.ADMIN));
        ticket.setAssignedTo(assignee);
        return ticket;
    }

    private final AuthenticatedUser admin = AuthenticatedUser.from(user(1, UserRole.ADMIN));
    private final User agentA = user(2, UserRole.SUPPORT_AGENT);
    private final User agentB = user(3, UserRole.SUPPORT_AGENT);
    private final AuthenticatedUser asAgentA = AuthenticatedUser.from(agentA);

    @Test
    void adminAccessesEveryTicket() {
        assertThat(policy.canAccess(admin, ticketAssignedTo(null))).isTrue();
        assertThat(policy.canAccess(admin, ticketAssignedTo(agentB))).isTrue();
    }

    @Test
    void agentAccessesOwnAndUnassignedTickets() {
        assertThat(policy.canAccess(asAgentA, ticketAssignedTo(agentA))).isTrue();
        assertThat(policy.canAccess(asAgentA, ticketAssignedTo(null))).isTrue();
    }

    @Test
    void agentCannotAccessAnotherAgentsTicket() {
        assertThat(policy.canAccess(asAgentA, ticketAssignedTo(agentB))).isFalse();
    }

    @Test
    void inaccessibleTicketLooksExactlyLikeAMissingOne() {
        Ticket othersTicket = ticketAssignedTo(agentB);

        assertThatThrownBy(() -> policy.requireAccessible(Optional.of(othersTicket), 42L, asAgentA))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Ticket 42 not found");
        assertThatThrownBy(() -> policy.requireAccessible(Optional.empty(), 42L, asAgentA))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Ticket 42 not found");
    }

    @Test
    void accessibleTicketIsReturned() {
        Ticket own = ticketAssignedTo(agentA);

        assertThat(policy.requireAccessible(Optional.of(own), 42L, asAgentA)).isSameAs(own);
    }
}
