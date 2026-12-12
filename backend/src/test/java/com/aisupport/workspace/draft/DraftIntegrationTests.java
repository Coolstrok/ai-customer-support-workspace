package com.aisupport.workspace.draft;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.aisupport.workspace.ai.AnswerGuardrails;
import com.aisupport.workspace.customer.Customer;
import com.aisupport.workspace.customer.CustomerRepository;
import com.aisupport.workspace.knowledge.ChunkDraft;
import com.aisupport.workspace.knowledge.ChunkStore;
import com.aisupport.workspace.knowledge.DocumentType;
import com.aisupport.workspace.knowledge.KnowledgeDocument;
import com.aisupport.workspace.knowledge.KnowledgeDocumentRepository;
import com.aisupport.workspace.knowledge.StoredChunk;
import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.FakeChatModel;
import com.aisupport.workspace.support.FakeEmbeddingModel;
import com.aisupport.workspace.support.TestUsers;
import com.aisupport.workspace.ticket.Ticket;
import com.aisupport.workspace.ticket.TicketMessage;
import com.aisupport.workspace.ticket.TicketMessageRepository;
import com.aisupport.workspace.ticket.TicketRepository;
import com.aisupport.workspace.ticket.TicketStatus;
import com.aisupport.workspace.user.User;
import com.google.genai.errors.ApiException;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tasks 6.11 and 6.12: the whole draft flow with the fake AI beans. Word-overlap vectors make the retrieval
 * predictable: the ticket query "vorplex quandry plimsoll ructic" matches chunk 0 fully (1.0), chunk 1 half (0.5)
 * and chunk 2 a quarter (0.25, below the 0.3 threshold). Same properties as RetrievalIntegrationTests, so the
 * Spring context is shared.
 */
@Transactional
@TestPropertySource(properties = {"app.rag.top-k=3", "app.rag.min-similarity=0.3"})
class DraftIntegrationTests extends AbstractIntegrationTest {

    private static final String GROUNDED = "{\"answer\":\"Hi Dana, duplicates are refunded [C2]. See also [C1, C7].\","
            + "\"citedContextIds\":[\"C2\",\"C1\",\"C7\"],\"confidence\":0.85,\"insufficientContext\":false}";

    @Autowired private MockMvc mvc;
    @Autowired private TestUsers testUsers;
    @Autowired private FakeChatModel chat;
    @Autowired private FakeEmbeddingModel embeddingModel;
    @Autowired private TicketRepository tickets;
    @Autowired private TicketMessageRepository messages;
    @Autowired private CustomerRepository customers;
    @Autowired private KnowledgeDocumentRepository documents;
    @Autowired private ChunkStore chunks;
    @Autowired private AiDraftRepository drafts;
    @Autowired private JdbcTemplate jdbc;

    private User agent;
    private Ticket ticket;
    private long documentId;

    @BeforeEach
    void setUp() {
        chat.reset();
        embeddingModel.reset();
        agent = testUsers.agent();
        documentId = readyDocument("Vorplex refunds", List.of(
                "vorplex quandry plimsoll ructic",
                "vorplex quandry zibber zabbel",
                "vorplex abbot cimmer dorrel"));
        ticket = ticket("vorplex quandry", "plimsoll ructic");
    }

    private Ticket ticket(String subject, String message) {
        Customer customer = customers.save(new Customer("Dana", "dana-" + UUID.randomUUID() + "@example.com"));
        Ticket created = new Ticket(customer, subject, testUsers.admin());
        created.setAssignedTo(agent);
        tickets.save(created);
        messages.save(TicketMessage.fromCustomer(created, message));
        tickets.flush();
        return created;
    }

    private long readyDocument(String title, List<String> texts) {
        KnowledgeDocument document = new KnowledgeDocument(title, "doc.md", DocumentType.MARKDOWN, 100,
                (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", ""), texts.size(), testUsers.admin());
        document.startProcessing();
        document.markReady("fake");
        long id = documents.saveAndFlush(document).getId();
        List<ChunkDraft> drafts = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            drafts.add(new ChunkDraft(i, i + 1, texts.get(i), 4));
        }
        chunks.insert(id, drafts);
        List<StoredChunk> stored = chunks.findUnembedded(id, texts.size());
        chunks.saveEmbeddings(stored, stored.stream().map(c -> FakeEmbeddingModel.vectorOf(c.content())).toList());
        return id;
    }

    private ResultActions generate(Ticket target, User as) throws Exception {
        return mvc.perform(post("/api/v1/tickets/" + target.getId() + "/drafts")
                .header(HttpHeaders.AUTHORIZATION, testUsers.bearer(as)));
    }

    private long draftId(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    private List<String> draftAudit(long draftId) {
        return jdbc.queryForList("SELECT action || ' ' || coalesce(details::text, '') FROM audit_logs "
                + "WHERE entity_type = 'DRAFT' AND entity_id = ? ORDER BY id", String.class, draftId);
    }

    @Test
    void groundedDraftKeepsOnlyRealCitationsRenumberedWithSnapshots() throws Exception {
        chat.reply(GROUNDED);

        ResultActions result = generate(ticket, agent)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.ticketId").value(ticket.getId()))
                .andExpect(jsonPath("$.aiOriginalContent").value("Hi Dana, duplicates are refunded [1]. See also [2]."))
                .andExpect(jsonPath("$.insufficientContext").value(false))
                .andExpect(jsonPath("$.confidence").value(0.85))
                .andExpect(jsonPath("$.lowConfidence").value(false))
                .andExpect(jsonPath("$.retrievalTopSimilarity").value(1.0))
                .andExpect(jsonPath("$.citations.length()").value(2))
                .andExpect(jsonPath("$.citations[0].rank").value(1))
                .andExpect(jsonPath("$.citations[0].chunkIndex").value(1))
                .andExpect(jsonPath("$.citations[0].pageNumber").value(2))
                .andExpect(jsonPath("$.citations[0].documentId").value(documentId))
                .andExpect(jsonPath("$.citations[0].documentTitle").value("Vorplex refunds"))
                .andExpect(jsonPath("$.citations[0].excerpt").value("vorplex quandry zibber zabbel"))
                .andExpect(jsonPath("$.citations[0].similarity").value(0.5))
                .andExpect(jsonPath("$.citations[1].chunkIndex").value(0))
                .andExpect(jsonPath("$.modelName").value(FakeChatModel.MODEL))
                .andExpect(jsonPath("$.promptVersion").value("answer-v1"))
                .andExpect(jsonPath("$.latencyMs").isNumber())
                .andExpect(jsonPath("$.requestedBy.id").value(agent.getId()))
                .andExpect(jsonPath("$.errorMessage").isEmpty());
        long id = draftId(result);
        result.andExpect(header().string(HttpHeaders.LOCATION, "/api/v1/drafts/" + id));

        String prompt = chat.prompts().getFirst().getUserMessage().getText();
        assertThat(prompt).contains("<context id=\"C1\" source=\"Vorplex refunds, page 1\">")
                .contains("<context id=\"C2\"").doesNotContain("<context id=\"C3\"")
                .doesNotContain("vorplex abbot cimmer dorrel");
        assertThat(draftAudit(id)).singleElement().asString().startsWith("DRAFT_GENERATED")
                .contains("\"droppedCitations\": 1").contains("\"status\": \"DRAFT\"");
        assertThat(tickets.findById(ticket.getId()).orElseThrow().getStatus()).isEqualTo(TicketStatus.OPEN);
    }

    @Test
    void aNewDraftSupersedesTheOpenOneAndHistoryIsNewestFirst() throws Exception {
        chat.reply(GROUNDED);
        chat.reply(GROUNDED);
        long first = draftId(generate(ticket, agent).andExpect(status().isCreated()));
        long second = draftId(generate(ticket, agent).andExpect(status().isCreated()));

        assertThat(drafts.findById(first).orElseThrow().getStatus()).isEqualTo(DraftStatus.SUPERSEDED);
        assertThat(draftAudit(second).getFirst()).contains("\"supersededDraftId\": " + first);
        mvc.perform(get("/api/v1/tickets/" + ticket.getId() + "/drafts").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(agent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(second))
                .andExpect(jsonPath("$[0].status").value("DRAFT"))
                .andExpect(jsonPath("$[1].status").value("SUPERSEDED"))
                .andExpect(jsonPath("$[1].citations.length()").value(2));
    }

    @Test
    void nothingRelevantMeansNoModelCallAnInsufficientDraftAndEscalation() throws Exception {
        Ticket unrelated = ticket("zzqx wwpt", "kkrv yyob");

        long id = draftId(generate(unrelated, agent)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("INSUFFICIENT_CONTEXT"))
                .andExpect(jsonPath("$.insufficientContext").value(true))
                .andExpect(jsonPath("$.aiOriginalContent").value(AnswerGuardrails.INSUFFICIENT_CONTEXT_MESSAGE))
                .andExpect(jsonPath("$.citations").isEmpty())
                .andExpect(jsonPath("$.modelName").isEmpty())
                .andExpect(jsonPath("$.promptVersion").isEmpty()));

        assertThat(chat.prompts()).as("the retrieval gate: no LLM call").isEmpty();
        Ticket escalated = tickets.findById(unrelated.getId()).orElseThrow();
        assertThat(escalated.getStatus()).isEqualTo(TicketStatus.ESCALATED);
        assertThat(escalated.getEscalationReason()).contains("no reliable answer").contains("draft " + id);
        assertThat(draftAudit(id).getFirst()).contains("\"modelCalled\": false");
    }

    @Test
    void anAnswerWithOnlyInventedCitationsIsInsufficient() throws Exception {
        chat.reply("{\"answer\":\"You get a full refund and a voucher [C9].\",\"citedContextIds\":[\"C9\"],"
                + "\"confidence\":0.95,\"insufficientContext\":false}");

        generate(ticket, agent)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("INSUFFICIENT_CONTEXT"))
                .andExpect(jsonPath("$.aiOriginalContent").value(AnswerGuardrails.INSUFFICIENT_CONTEXT_MESSAGE))
                .andExpect(jsonPath("$.modelName").value(FakeChatModel.MODEL))
                .andExpect(jsonPath("$.citations").isEmpty());
        assertThat(tickets.findById(ticket.getId()).orElseThrow().getStatus()).isEqualTo(TicketStatus.ESCALATED);
    }

    @Test
    void lowConfidenceIsFlagged() throws Exception {
        chat.reply(GROUNDED.replace("0.85", "0.4"));

        generate(ticket, agent).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.lowConfidence").value(true));
    }

    @Test
    void rateLimitIs503WithAFailedDraftAndTheOpenDraftUntouched() throws Exception {
        chat.reply(GROUNDED);
        long open = draftId(generate(ticket, agent));
        long version = tickets.findById(ticket.getId()).orElseThrow().getVersion();
        chat.fail(new ApiException(429, "RESOURCE_EXHAUSTED", "secret quota detail"));
        chat.fail(new ApiException(429, "RESOURCE_EXHAUSTED", "secret quota detail"));

        String body = generate(ticket, agent)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("AI provider unavailable"))
                .andExpect(jsonPath("$.draftId").isNumber())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("secret");
        long failedId = ((Number) JsonPath.read(body, "$.draftId")).longValue();
        AiDraft failed = drafts.findById(failedId).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(DraftStatus.FAILED);
        assertThat(failed.getErrorMessage()).isNotBlank().doesNotContain("secret");
        assertThat(failed.getCitations()).isEmpty();
        assertThat(drafts.findById(open).orElseThrow().getStatus()).as("still usable").isEqualTo(DraftStatus.DRAFT);
        assertThat(tickets.findById(ticket.getId()).orElseThrow().getVersion()).as("ticket unchanged").isEqualTo(version);
        assertThat(draftAudit(failedId)).singleElement().asString().startsWith("DRAFT_GENERATION_FAILED");
        mvc.perform(get("/api/v1/drafts/" + failedId).header(HttpHeaders.AUTHORIZATION, testUsers.bearer(agent)))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.errorMessage").isNotEmpty());
    }

    @Test
    void unusableOutputTwiceIs502() throws Exception {
        chat.reply("not json");
        chat.reply("still not json");

        generate(ticket, agent)
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.title").value("AI provider error"))
                .andExpect(jsonPath("$.draftId").isNumber());
        assertThat(drafts.findByTicketIdOrderByCreatedAtDescIdDesc(ticket.getId()))
                .singleElement().extracting(AiDraft::getStatus).isEqualTo(DraftStatus.FAILED);
    }

    @Test
    void embeddingFailureIs503WithoutCallingTheModel() throws Exception {
        embeddingModel.failNext(10, () -> new IllegalStateException("boom"));

        generate(ticket, agent).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.draftId").isNumber());
        assertThat(chat.prompts()).isEmpty();
    }

    @Test
    void accessRulesAndClosedTickets() throws Exception {
        chat.reply(GROUNDED);
        long id = draftId(generate(ticket, agent).andExpect(status().isCreated()));
        User outsider = testUsers.agent();

        generate(ticket, outsider).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/tickets/" + ticket.getId() + "/drafts").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(outsider)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/drafts/" + id).header(HttpHeaders.AUTHORIZATION, testUsers.bearer(outsider)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/drafts/" + id).header(HttpHeaders.AUTHORIZATION, testUsers.bearer(testUsers.admin())))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/tickets/" + ticket.getId() + "/drafts")).andExpect(status().isUnauthorized());

        Ticket resolved = tickets.findById(ticket.getId()).orElseThrow();
        resolved.changeStatus(TicketStatus.IN_PROGRESS, Instant.now());
        resolved.changeStatus(TicketStatus.RESOLVED, Instant.now());
        tickets.flush();
        generate(resolved, agent).andExpect(status().isConflict());
        assertThat(chat.prompts()).hasSize(1);
    }
}
