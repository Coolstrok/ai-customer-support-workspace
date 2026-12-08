package com.aisupport.workspace.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.aisupport.workspace.customer.Customer;
import com.aisupport.workspace.customer.CustomerRepository;
import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.TestUsers;
import com.aisupport.workspace.user.User;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** Tasks 4.4–4.7, 4.9 and 4.10 through the real security chain and database. */
@Transactional
class TicketIntegrationTests extends AbstractIntegrationTest {

    private static final String TICKETS = "/api/v1/tickets";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private CustomerRepository customers;

    @Autowired
    private TicketRepository tickets;

    @Autowired
    private JdbcTemplate jdbc;

    private User admin;
    private User agentA;
    private User agentB;
    private Customer customer;

    @BeforeEach
    void setUp() {
        // Nested classes must inherit the rolled-back test transaction; fail loudly if they ever stop doing so.
        assertThat(TestTransaction.isActive()).as("test transaction").isTrue();
        admin = testUsers.admin();
        agentA = testUsers.agent();
        agentB = testUsers.agent();
        customer = customers.saveAndFlush(new Customer("Dana Lee", "dana-" + UUID.randomUUID() + "@example.com"));
    }

    // ---- helpers ----

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, testUsers.bearer(user)));
    }

    private ResultActions as(User user, MockHttpServletRequestBuilder request, String json) throws Exception {
        return as(user, request.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private Ticket ticket(String subject, User assignee) {
        Ticket ticket = new Ticket(customer, subject, admin);
        ticket.setAssignedTo(assignee);
        return tickets.saveAndFlush(ticket);
    }

    private Ticket ticketIn(TicketStatus status, User assignee) {
        Ticket ticket = new Ticket(customer, "In " + status, admin);
        ticket.setAssignedTo(assignee);
        switch (status) {
            case OPEN -> { }
            case IN_PROGRESS -> ticket.changeStatus(TicketStatus.IN_PROGRESS, Instant.now());
            case WAITING_ON_CUSTOMER -> ticket.changeStatus(TicketStatus.WAITING_ON_CUSTOMER, Instant.now());
            case ESCALATED -> ticket.escalate("test");
            case RESOLVED -> {
                ticket.changeStatus(TicketStatus.IN_PROGRESS, Instant.now());
                ticket.changeStatus(TicketStatus.RESOLVED, Instant.now());
            }
            case CLOSED -> {
                ticket.changeStatus(TicketStatus.IN_PROGRESS, Instant.now());
                ticket.changeStatus(TicketStatus.RESOLVED, Instant.now());
                ticket.changeStatus(TicketStatus.CLOSED, Instant.now());
            }
        }
        return tickets.saveAndFlush(ticket);
    }

    private List<Integer> listedIds(User user, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get(TICKETS).param("size", "100");
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        String body = as(user, request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.content[*].id");
    }

    private List<String> auditActions(Long ticketId) {
        return jdbc.queryForList("SELECT action FROM audit_logs WHERE entity_type = 'TICKET' AND entity_id = ? "
                + "ORDER BY id", String.class, ticketId);
    }

    private static int id(Ticket ticket) {
        return ticket.getId().intValue();
    }

    // ---- 4.4 create ----

    @Nested
    class Create {

        @Test
        void createsAnOpenPendingTicketWithTheCustomersFirstMessage() throws Exception {
            String body = as(agentA, post(TICKETS), """
                    {"customerId":%d,"subject":" Charged twice ","message":"I was billed twice in October."}"""
                    .formatted(customer.getId()))
                    .andExpect(status().isCreated())
                    .andExpect(header().string(HttpHeaders.LOCATION, containsString(TICKETS + "/")))
                    .andExpect(jsonPath("$.subject").value("Charged twice"))
                    .andExpect(jsonPath("$.status").value("OPEN"))
                    .andExpect(jsonPath("$.category").value("GENERAL"))
                    .andExpect(jsonPath("$.priority").value("MEDIUM"))
                    .andExpect(jsonPath("$.classification.status").value("PENDING"))
                    .andExpect(jsonPath("$.customer.id").value(customer.getId()))
                    .andExpect(jsonPath("$.assignee").doesNotExist())
                    .andExpect(jsonPath("$.version").value(0))
                    .andReturn().getResponse().getContentAsString();
            long ticketId = ((Number) JsonPath.read(body, "$.id")).longValue();

            as(agentA, get(TICKETS + "/" + ticketId + "/messages"))
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].type").value("CUSTOMER"))
                    .andExpect(jsonPath("$[0].body").value("I was billed twice in October."));
            assertThat(auditActions(ticketId)).containsExactly("TICKET_CREATED");
            assertThat(jdbc.queryForObject("SELECT created_by_id FROM tickets WHERE id = ?", Long.class, ticketId))
                    .isEqualTo(agentA.getId());
        }

        @Test
        void unknownCustomerIs404AndInvalidBodyIs400() throws Exception {
            as(agentA, post(TICKETS), """
                    {"customerId":999999999,"subject":"S","message":"M"}""")
                    .andExpect(status().isNotFound());
            as(agentA, post(TICKETS), """
                    {"subject":"","message":""}""")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.length()").value(3));
        }
    }

    // ---- 4.5 list and scoping ----

    @Nested
    class ListAndScoping {

        @Test
        void agentSeesOwnAndUnassignedTicketsButNeverAnotherAgents() throws Exception {
            Ticket own = ticket("Own", agentA);
            Ticket unassigned = ticket("Unassigned", null);
            Ticket others = ticket("Others", agentB);
            String customerFilter = customer.getId().toString();

            String body = as(agentA, get("/api/v1/customers/" + customerFilter + "/tickets").param("size", "100"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(2))
                    .andReturn().getResponse().getContentAsString();
            assertThat(JsonPath.<List<Integer>>read(body, "$.content[*].id"))
                    .containsExactlyInAnyOrder(id(own), id(unassigned));

            assertThat(listedIds(agentA, "q", "Others")).doesNotContain(id(others));
            assertThat(listedIds(agentA, "assignee", agentB.getId().toString())).isEmpty();
            assertThat(listedIds(admin, "assignee", agentB.getId().toString())).contains(id(others));
        }

        @Test
        void filtersByStatusPriorityCategoryAndAssignee() throws Exception {
            Ticket mine = ticket("Mine", agentA);
            Ticket open = ticket("Open unassigned", null);
            Ticket inProgress = ticketIn(TicketStatus.IN_PROGRESS, null);
            inProgress.setPriority(TicketPriority.URGENT);
            inProgress.setCategory(TicketCategory.BILLING);
            tickets.saveAndFlush(inProgress);

            assertThat(listedIds(agentA, "assignee", "me")).contains(id(mine)).doesNotContain(id(open));
            assertThat(listedIds(agentA, "assignee", "unassigned")).contains(id(open), id(inProgress))
                    .doesNotContain(id(mine));
            assertThat(listedIds(admin, "status", "IN_PROGRESS")).contains(id(inProgress)).doesNotContain(id(open));
            assertThat(listedIds(admin, "priority", "URGENT")).contains(id(inProgress)).doesNotContain(id(open));
            assertThat(listedIds(admin, "category", "BILLING")).contains(id(inProgress)).doesNotContain(id(open));
        }

        @Test
        void freeTextMatchesSubjectAndCustomer() throws Exception {
            Ticket bySubject = ticket("Refund for order 7781-unique", null);
            Customer other = customers.saveAndFlush(new Customer("Xavier Uniquename", "xu-" + UUID.randomUUID()
                    + "@example.com"));
            Ticket byCustomer = tickets.saveAndFlush(new Ticket(other, "Something", admin));

            assertThat(listedIds(admin, "q", "7781-UNIQUE")).containsExactly(id(bySubject));
            assertThat(listedIds(admin, "q", "uniquename")).containsExactly(id(byCustomer));
        }

        @Test
        void badFiltersAre400() throws Exception {
            as(agentA, get(TICKETS).param("assignee", "someone")).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("assignee"));
            as(agentA, get(TICKETS).param("sort", "priority")).andExpect(status().isBadRequest());
            as(agentA, get(TICKETS).param("status", "NOPE")).andExpect(status().isBadRequest());
        }

        @Test
        void unknownCustomersTicketsIs404() throws Exception {
            as(agentA, get("/api/v1/customers/999999999/tickets")).andExpect(status().isNotFound());
        }
    }

    // ---- 4.6 detail, status, assignment, escalation ----

    @Nested
    class Changes {

        @Test
        void anotherAgentsTicketIs404OnEveryEndpoint() throws Exception {
            Ticket others = ticket("Others", agentB);
            String path = TICKETS + "/" + others.getId();

            as(agentA, get(path)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.detail").value("Ticket " + others.getId() + " not found"));
            as(agentA, get(path + "/messages")).andExpect(status().isNotFound());
            as(agentA, post(path + "/messages"), "{\"type\":\"INTERNAL_NOTE\",\"body\":\"x\"}")
                    .andExpect(status().isNotFound());
            as(agentA, patch(path + "/status"), "{\"status\":\"IN_PROGRESS\",\"version\":0}")
                    .andExpect(status().isNotFound());
            as(agentA, patch(path + "/assignment"), "{\"assigneeId\":%d,\"version\":0}".formatted(agentA.getId()))
                    .andExpect(status().isNotFound());
            as(agentA, post(path + "/escalate"), "{\"reason\":\"x\"}").andExpect(status().isNotFound());
            as(agentB, get(path)).andExpect(status().isOk());
        }

        @Test
        void statusChangeReturnsTheNewVersionWhichTheNextChangeUses() throws Exception {
            Ticket ticket = ticket("Flow", agentA);
            String path = TICKETS + "/" + ticket.getId() + "/status";

            as(agentA, patch(path), "{\"status\":\"IN_PROGRESS\",\"version\":0}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                    .andExpect(jsonPath("$.version").value(1));
            as(agentA, patch(path), "{\"status\":\"RESOLVED\",\"version\":1}")
                    .andExpect(jsonPath("$.status").value("RESOLVED"))
                    .andExpect(jsonPath("$.resolvedAt").isString())
                    .andExpect(jsonPath("$.version").value(2));
            assertThat(jdbc.queryForList("SELECT details->>'to' FROM audit_logs WHERE action = 'TICKET_STATUS_CHANGED' "
                    + "AND entity_id = ? ORDER BY id", String.class, ticket.getId()))
                    .containsExactly("IN_PROGRESS", "RESOLVED");
        }

        @Test
        void invalidTransitionIs409() throws Exception {
            Ticket ticket = ticket("Open", agentA);

            as(agentA, patch(TICKETS + "/" + ticket.getId() + "/status"), "{\"status\":\"CLOSED\",\"version\":0}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.title").value("Invalid state transition"))
                    .andExpect(jsonPath("$.detail").value("Cannot change status from OPEN to CLOSED"));
        }

        @Test
        void staleVersionIs409() throws Exception {
            Ticket ticket = ticket("Stale", agentA);
            String path = TICKETS + "/" + ticket.getId();
            as(agentA, patch(path + "/status"), "{\"status\":\"IN_PROGRESS\",\"version\":0}").andExpect(status().isOk());

            as(agentA, patch(path + "/status"), "{\"status\":\"RESOLVED\",\"version\":0}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.title").value("Concurrent modification"));
            as(agentA, patch(path + "/assignment"), "{\"assigneeId\":null,\"version\":0}")
                    .andExpect(status().isConflict());
        }

        @Test
        void escalatedAndWaitingCannotBeSetThroughTheStatusEndpoint() throws Exception {
            Ticket ticket = ticket("Manual", agentA);
            String path = TICKETS + "/" + ticket.getId() + "/status";

            as(agentA, patch(path), "{\"status\":\"ESCALATED\",\"version\":0}")
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("status"));
            as(agentA, patch(path), "{\"status\":\"WAITING_ON_CUSTOMER\",\"version\":0}")
                    .andExpect(status().isBadRequest());
        }

        @Test
        void onlyAdminsMoveATicketOutOfEscalated() throws Exception {
            Ticket ticket = ticketIn(TicketStatus.ESCALATED, agentA);
            String path = TICKETS + "/" + ticket.getId() + "/status";
            String body = "{\"status\":\"IN_PROGRESS\",\"version\":%d}".formatted(ticket.getVersion());

            as(agentA, patch(path), body).andExpect(status().isForbidden());
            as(admin, patch(path), body).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        }

        @Test
        void agentCanTakeAnUnassignedTicketAndReleaseItButNotGiveItAway() throws Exception {
            Ticket ticket = ticket("Queue", null);
            String path = TICKETS + "/" + ticket.getId() + "/assignment";

            as(agentA, patch(path), "{\"assigneeId\":%d,\"version\":0}".formatted(agentB.getId()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.detail").value("Agents can only assign tickets to themselves"));
            as(agentA, patch(path), "{\"assigneeId\":%d,\"version\":0}".formatted(agentA.getId()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.assignee.id").value(agentA.getId()))
                    .andExpect(jsonPath("$.version").value(1));
            as(agentA, patch(path), "{\"assigneeId\":null,\"version\":1}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.assignee").doesNotExist());
        }

        @Test
        void adminAssignsToAnyActiveUserButNotAnInactiveOne() throws Exception {
            Ticket ticket = ticket("Admin assigns", null);
            String path = TICKETS + "/" + ticket.getId() + "/assignment";
            User inactive = testUsers.agent();
            inactive.deactivate();
            testUsers.save(inactive);

            as(admin, patch(path), "{\"assigneeId\":%d,\"version\":0}".formatted(inactive.getId()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("assigneeId"));
            as(admin, patch(path), "{\"assigneeId\":%d,\"version\":0}".formatted(agentB.getId()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.assignee.fullName").value(agentB.getFullName()));
            assertThat(jdbc.queryForObject("SELECT details->>'to' FROM audit_logs WHERE action = 'TICKET_ASSIGNED' "
                    + "AND entity_id = ?", String.class, ticket.getId())).isEqualTo(agentB.getId().toString());
        }

        @Test
        void escalationRecordsTheReasonAndCannotRepeat() throws Exception {
            Ticket ticket = ticket("Escalate me", agentA);
            String path = TICKETS + "/" + ticket.getId() + "/escalate";

            as(agentA, post(path), "{\"reason\":\" Customer threatens chargeback \"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ESCALATED"))
                    .andExpect(jsonPath("$.escalationReason").value("Customer threatens chargeback"));
            as(agentA, post(path), "{\"reason\":\"again\"}").andExpect(status().isConflict());
            as(agentA, post(path), "{\"reason\":\" \"}").andExpect(status().isBadRequest());
            assertThat(jdbc.queryForObject("SELECT details->>'reason' FROM audit_logs WHERE action = 'TICKET_ESCALATED' "
                    + "AND entity_id = ?", String.class, ticket.getId())).isEqualTo("Customer threatens chargeback");
        }
    }

    // ---- 4.7 messages ----

    @Nested
    class Messages {

        @Test
        void notesAndCustomerMessagesAreAddedOldestFirst() throws Exception {
            Ticket ticket = ticket("Thread", agentA);
            String path = TICKETS + "/" + ticket.getId() + "/messages";

            as(agentA, post(path), "{\"type\":\"CUSTOMER\",\"body\":\"First\"}").andExpect(status().isCreated())
                    .andExpect(jsonPath("$.author").doesNotExist());
            as(agentA, post(path), "{\"type\":\"INTERNAL_NOTE\",\"body\":\"Checked billing\"}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.author.id").value(agentA.getId()));

            as(agentA, get(path))
                    .andExpect(jsonPath("$[0].body").value("First"))
                    .andExpect(jsonPath("$[1].type").value("INTERNAL_NOTE"));
        }

        @Test
        void agentReplyCannotBePostedDirectly() throws Exception {
            Ticket ticket = ticket("No direct replies", agentA);

            as(agentA, post(TICKETS + "/" + ticket.getId() + "/messages"), "{\"type\":\"AGENT_REPLY\",\"body\":\"Hi\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].message").value("AGENT_REPLY messages are created only by approving a draft"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM ticket_messages WHERE ticket_id = ?", Integer.class,
                    ticket.getId())).isZero();
        }

        @Test
        void customerMessageMovesAWaitingTicketBackToInProgress() throws Exception {
            Ticket ticket = ticketIn(TicketStatus.WAITING_ON_CUSTOMER, agentA);

            as(agentA, post(TICKETS + "/" + ticket.getId() + "/messages"), "{\"type\":\"CUSTOMER\",\"body\":\"Any news?\"}")
                    .andExpect(status().isCreated());

            as(agentA, get(TICKETS + "/" + ticket.getId())).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
            assertThat(jdbc.queryForObject("SELECT details->>'reason' FROM audit_logs WHERE action = 'TICKET_STATUS_CHANGED' "
                    + "AND entity_id = ?", String.class, ticket.getId())).isEqualTo("CUSTOMER_REPLIED");
        }

        @Test
        void internalNoteDoesNotChangeAWaitingTicket() throws Exception {
            Ticket ticket = ticketIn(TicketStatus.WAITING_ON_CUSTOMER, agentA);

            as(agentA, post(TICKETS + "/" + ticket.getId() + "/messages"), "{\"type\":\"INTERNAL_NOTE\",\"body\":\"Wait\"}")
                    .andExpect(status().isCreated());

            as(agentA, get(TICKETS + "/" + ticket.getId())).andExpect(jsonPath("$.status").value("WAITING_ON_CUSTOMER"));
        }

        @Test
        void closedTicketRejectsCustomerMessagesButAcceptsNotes() throws Exception {
            Ticket ticket = ticketIn(TicketStatus.CLOSED, agentA);
            String path = TICKETS + "/" + ticket.getId() + "/messages";

            as(agentA, post(path), "{\"type\":\"CUSTOMER\",\"body\":\"Hello?\"}").andExpect(status().isConflict());
            as(agentA, post(path), "{\"type\":\"INTERNAL_NOTE\",\"body\":\"Archived\"}").andExpect(status().isCreated());
        }
    }
}
