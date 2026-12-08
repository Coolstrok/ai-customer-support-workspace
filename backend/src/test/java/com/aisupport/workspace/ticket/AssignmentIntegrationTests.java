package com.aisupport.workspace.ticket;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.aisupport.workspace.customer.Customer;
import com.aisupport.workspace.customer.CustomerRepository;
import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.TestUsers;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Task 4.8 against the real database: the load query and auto-assignment. */
@Transactional
class AssignmentIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    private AssignmentService assignmentService;

    @Autowired
    private TicketRepository tickets;

    @Autowired
    private CustomerRepository customers;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private JdbcTemplate jdbc;

    private User admin;
    private Customer customer;

    @BeforeEach
    void setUp() {
        // Only this test's agents compete for tickets.
        jdbc.update("UPDATE users SET active = false WHERE role = 'SUPPORT_AGENT'");
        admin = testUsers.admin();
        customer = customers.saveAndFlush(new Customer("Dana", "dana-" + UUID.randomUUID() + "@example.com"));
    }

    private Ticket ticket(User assignee, TicketStatus status) {
        Ticket ticket = new Ticket(customer, "Subject", admin);
        ticket.setAssignedTo(assignee);
        if (status == TicketStatus.RESOLVED) {
            ticket.changeStatus(TicketStatus.IN_PROGRESS, Instant.now());
            ticket.changeStatus(TicketStatus.RESOLVED, Instant.now());
        }
        return tickets.saveAndFlush(ticket);
    }

    @Test
    void loadCountsOnlyOpenTicketsOfActiveAgents() {
        User busy = testUsers.agent();
        User idle = testUsers.agent();
        User inactive = testUsers.agent();
        inactive.deactivate();
        testUsers.save(inactive);
        ticket(busy, TicketStatus.OPEN);
        ticket(busy, TicketStatus.OPEN);
        ticket(busy, TicketStatus.RESOLVED);
        ticket(inactive, TicketStatus.OPEN);

        Map<Long, Long> loads = tickets.loadsByRole(UserRole.SUPPORT_AGENT, AssignmentService.OPEN_STATUSES).stream()
                .collect(Collectors.toMap(AgentLoad::agentId, AgentLoad::openTickets));

        assertThat(loads).containsExactlyInAnyOrderEntriesOf(Map.of(busy.getId(), 2L, idle.getId(), 0L));
    }

    @Test
    void autoAssignPicksTheLeastLoadedAgentAndAuditsAsSystem() {
        User busy = testUsers.agent();
        User idle = testUsers.agent();
        ticket(busy, TicketStatus.OPEN);
        Ticket incoming = ticket(null, TicketStatus.OPEN);

        assertThat(assignmentService.autoAssign(incoming)).map(User::getId).contains(idle.getId());
        tickets.flush();

        assertThat(jdbc.queryForMap("SELECT actor_type, details->>'reason' AS reason FROM audit_logs "
                + "WHERE action = 'TICKET_ASSIGNED' AND entity_id = ?", incoming.getId()))
                .containsEntry("actor_type", "SYSTEM")
                .containsEntry("reason", "AUTO_ASSIGNED");
    }

    @Test
    void alreadyAssignedTicketIsLeftAlone() {
        User agent = testUsers.agent();
        testUsers.agent();
        Ticket owned = ticket(agent, TicketStatus.OPEN);

        assertThat(assignmentService.autoAssign(owned)).isEmpty();
        assertThat(owned.getAssignedTo().getId()).isEqualTo(agent.getId());
    }

    @Test
    void noActiveAgentsLeavesTheTicketUnassigned() {
        Ticket incoming = ticket(null, TicketStatus.OPEN);

        assertThat(assignmentService.autoAssign(incoming)).isEmpty();
        assertThat(incoming.getAssignedTo()).isNull();
    }
}
