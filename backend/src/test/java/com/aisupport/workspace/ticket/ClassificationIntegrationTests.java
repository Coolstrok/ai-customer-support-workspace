package com.aisupport.workspace.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

import com.aisupport.workspace.customer.Customer;
import com.aisupport.workspace.customer.CustomerRepository;
import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.FakeChatModel;
import com.aisupport.workspace.support.TestUsers;
import com.aisupport.workspace.user.User;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tasks 6.3 and 6.4 end to end: ticket creation → background classification → assignment and escalation,
 * the agent's override winning, the optimistic-lock retry, and the override/retry endpoints.
 * Not {@code @Transactional}: classification starts after the creating transaction commits.
 */
class ClassificationIntegrationTests extends AbstractIntegrationTest {

    private static final String BILLING_HIGH =
            "{\"category\":\"BILLING\",\"priority\":\"HIGH\",\"confidence\":0.93,\"rationale\":\"Duplicate charge\"}";

    @Autowired private MockMvc mvc;
    @Autowired private TestUsers testUsers;
    @Autowired private FakeChatModel chat;
    @Autowired private TicketRepository tickets;
    @Autowired private CustomerRepository customers;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;
    @MockitoSpyBean private AssignmentService assignmentService;

    private User admin;
    private User agent;
    private Customer customer;

    @BeforeEach
    void setUp() {
        chat.reset();
        admin = testUsers.admin();
        agent = testUsers.agent();
        customer = customers.saveAndFlush(new Customer("Dana", "dana-" + UUID.randomUUID() + "@example.com"));
    }

    private long create(String subject) throws Exception {
        String body = mvc.perform(post("/api/v1/tickets").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + customer.getId() + ",\"subject\":\"" + subject
                                + "\",\"message\":\"I see two identical charges on my card.\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.classification.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private Ticket awaitClassified(long id) {
        await().atMost(Duration.ofSeconds(10)).until(() -> tickets.findById(id)
                .map(ticket -> ticket.getClassificationStatus() != ClassificationStatus.PENDING
                        && (ticket.getClassificationStatus() != ClassificationStatus.OVERRIDDEN || ticket.getAiCategory() != null))
                .orElse(false));
        return tickets.findWithDetailsById(id).orElseThrow();
    }

    private List<String> audit(long id) {
        return jdbc.queryForList("SELECT action || ':' || actor_type FROM audit_logs WHERE entity_type = 'TICKET' "
                + "AND entity_id = ? ORDER BY id", String.class, id);
    }

    private long version(long id) {
        return tickets.findById(id).orElseThrow().getVersion();
    }

    @Test
    void classifiedTicketGetsTheAiValuesAnOwnerAndAuditEntries() throws Exception {
        chat.reply(BILLING_HIGH);

        Ticket ticket = awaitClassified(create("Charged twice"));

        assertThat(ticket.getClassificationStatus()).isEqualTo(ClassificationStatus.COMPLETED);
        assertThat(ticket.getCategory()).isEqualTo(TicketCategory.BILLING);
        assertThat(ticket.getPriority()).isEqualTo(TicketPriority.HIGH);
        assertThat(ticket.getAiConfidence()).isEqualByComparingTo(new BigDecimal("0.930"));
        assertThat(ticket.getAiRationale()).isEqualTo("Duplicate charge");
        assertThat(ticket.getClassificationPromptVersion()).isEqualTo("classify-v1");
        assertThat(ticket.getAssignedTo()).as("auto-assigned (FR-ASG-1)").isNotNull();
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.OPEN);
        assertThat(audit(ticket.getId())).containsExactly("TICKET_CREATED:USER", "TICKET_CLASSIFIED:AI",
                "TICKET_ASSIGNED:SYSTEM");
        assertThat(chat.prompts().getFirst().getUserMessage().getText())
                .contains("Charged twice", "I see two identical charges on my card.");
    }

    @Test
    void urgentTicketIsEscalatedAutomatically() throws Exception {
        chat.reply("{\"category\":\"ACCOUNT\",\"priority\":\"URGENT\",\"confidence\":0.95,\"rationale\":\"Takeover\"}");

        Ticket ticket = awaitClassified(create("Someone else is in my account"));

        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.ESCALATED);
        assertThat(ticket.getEscalationReason()).isEqualTo("Automatic: URGENT priority");
        assertThat(audit(ticket.getId())).contains("TICKET_ESCALATED:SYSTEM");
    }

    @Test
    void lowConfidenceIsEscalatedAutomatically() throws Exception {
        chat.reply("{\"category\":\"GENERAL\",\"priority\":\"LOW\",\"confidence\":0.3,\"rationale\":\"Vague\"}");

        Ticket ticket = awaitClassified(create("Question"));

        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.ESCALATED);
        assertThat(ticket.getEscalationReason()).isEqualTo("Automatic: classification confidence 0.30 is below 0.50");
    }

    @Test
    void failedClassificationKeepsTheDefaultsButStillAssigns() throws Exception {
        chat.reply("I think this is about billing");

        Ticket ticket = awaitClassified(create("Charged twice"));

        assertThat(ticket.getClassificationStatus()).isEqualTo(ClassificationStatus.FAILED);
        assertThat(ticket.getCategory()).isEqualTo(TicketCategory.GENERAL);
        assertThat(ticket.getPriority()).isEqualTo(TicketPriority.MEDIUM);
        assertThat(ticket.getAiCategory()).isNull();
        assertThat(ticket.getAssignedTo()).isNotNull();
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.OPEN);
        assertThat(audit(ticket.getId())).containsExactly("TICKET_CREATED:USER", "TICKET_CLASSIFICATION_FAILED:SYSTEM",
                "TICKET_ASSIGNED:SYSTEM");
    }

    @Test
    void agentOverrideMadeWhileTheAiIsWorkingWins() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        chat.replyAfter(release, "{\"category\":\"BILLING\",\"priority\":\"URGENT\",\"confidence\":0.95,\"rationale\":\"x\"}");
        long id = create("Charged twice");

        mvc.perform(patch("/api/v1/tickets/" + id + "/classification").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"SHIPPING\",\"priority\":\"LOW\",\"version\":" + version(id) + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classification.status").value("OVERRIDDEN"));
        release.countDown();

        Ticket ticket = awaitClassified(id);
        assertThat(ticket.getClassificationStatus()).isEqualTo(ClassificationStatus.OVERRIDDEN);
        assertThat(ticket.getCategory()).isEqualTo(TicketCategory.SHIPPING);
        assertThat(ticket.getPriority()).isEqualTo(TicketPriority.LOW);
        assertThat(ticket.getAiCategory()).as("AI suggestion still stored").isEqualTo(TicketCategory.BILLING);
        assertThat(ticket.getAiPriority()).isEqualTo(TicketPriority.URGENT);
        assertThat(ticket.getStatus()).as("the effective priority is the agent's LOW: no escalation")
                .isEqualTo(TicketStatus.OPEN);
    }

    @Test
    void aConcurrentChangeWhileApplyingIsRetriedAndKept() throws Exception {
        TransactionTemplate separate = new TransactionTemplate(transactionManager);
        separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        AtomicBoolean armed = new AtomicBoolean(true);
        long[] ticketId = new long[1];
        doAnswer(invocation -> {
            if (armed.getAndSet(false)) {
                // Another user assigns the ticket in their own transaction, after the worker loaded it.
                separate.executeWithoutResult(status -> jdbc.update(
                        "UPDATE tickets SET assigned_to_id = ?, version = version + 1 WHERE id = ?",
                        agent.getId(), ticketId[0]));
            }
            return invocation.callRealMethod();
        }).when(assignmentService).autoAssign(any());
        chat.respondWith(prompt -> BILLING_HIGH);
        CountDownLatch release = new CountDownLatch(1);
        chat.replyAfter(release, BILLING_HIGH);

        ticketId[0] = create("Charged twice");
        release.countDown();

        Ticket ticket = awaitClassified(ticketId[0]);
        assertThat(ticket.getAssignedTo().getId()).as("the other user's assignment is kept").isEqualTo(agent.getId());
        assertThat(ticket.getCategory()).isEqualTo(TicketCategory.BILLING);
        assertThat(audit(ticketId[0])).as("the failed attempt left no audit entry")
                .containsExactly("TICKET_CREATED:USER", "TICKET_CLASSIFIED:AI");
        verify(assignmentService, times(2)).autoAssign(any());
    }

    @Test
    void retryEndpointRunsClassificationAgain() throws Exception {
        chat.reply("garbage");
        long id = create("Charged twice");
        awaitClassified(id);
        chat.reply(BILLING_HIGH);

        mvc.perform(post("/api/v1/tickets/" + id + "/classification/retry")
                        .header(HttpHeaders.AUTHORIZATION, testUsers.bearer(admin)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.classification.status").value("PENDING"));

        Ticket ticket = awaitClassified(id);
        assertThat(ticket.getClassificationStatus()).isEqualTo(ClassificationStatus.COMPLETED);
        assertThat(ticket.getCategory()).isEqualTo(TicketCategory.BILLING);
        assertThat(audit(id)).contains("TICKET_CLASSIFICATION_RETRIED:USER");
    }

    @Test
    void overrideNeedsTheCurrentVersionAndAccess() throws Exception {
        long id = create("Charged twice");
        Ticket ticket = awaitClassified(id);
        User outsider = testUsers.agent();
        String body = "{\"category\":\"SHIPPING\",\"priority\":\"LOW\",\"version\":" + ticket.getVersion() + "}";

        mvc.perform(patch("/api/v1/tickets/" + id + "/classification").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"SHIPPING\",\"priority\":\"LOW\",\"version\":" + (ticket.getVersion() - 1) + "}"))
                .andExpect(status().isConflict());
        mvc.perform(patch("/api/v1/tickets/" + id + "/classification").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(outsider))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/v1/tickets/" + id + "/classification").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"REFUNDS\",\"priority\":\"LOW\",\"version\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/v1/tickets/" + id + "/classification").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("SHIPPING"))
                .andExpect(jsonPath("$.classification.aiCategory").value("GENERAL"));
        assertThat(audit(id)).last().isEqualTo("TICKET_CLASSIFICATION_OVERRIDDEN:USER");
        mvc.perform(get("/api/v1/tickets/" + id).header(HttpHeaders.AUTHORIZATION, testUsers.bearer(admin)))
                .andExpect(jsonPath("$.classification.status").value("OVERRIDDEN"));
    }
}
