package com.aisupport.workspace.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import com.aisupport.workspace.ai.EmbeddingFailedException;
import com.aisupport.workspace.ai.EmbeddingService;
import com.aisupport.workspace.config.RagProperties;
import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.FakeEmbeddingModel;
import com.aisupport.workspace.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tasks 6.5 and 6.6 against real pgvector. Vectors come from {@link FakeEmbeddingModel#vectorOf}, so similarity
 * is word overlap: with a 4-word query, a chunk sharing all 4 words scores 1.0, 2 words 0.5, 1 word 0.25.
 * The made-up words keep chunks committed by other test classes out of the top results.
 */
@Transactional
@TestPropertySource(properties = {"app.rag.top-k=3", "app.rag.min-similarity=0.3"})
class RetrievalIntegrationTests extends AbstractIntegrationTest {

    private static final String QUERY = "glorbix zantrel quiffle mervane";

    @Autowired private ChunkStore store;
    @Autowired private KnowledgeDocumentRepository documents;
    @Autowired private RetrievalService retrieval;
    @Autowired private EmbeddingService embeddings;
    @Autowired private FakeEmbeddingModel embeddingModel;
    @Autowired private TestUsers testUsers;
    @Autowired private MockMvc mvc;

    private long readyId;

    @BeforeEach
    void setUp() {
        embeddingModel.reset();
        readyId = document("Glorbix guide", DocumentStatus.READY, List.of(
                "glorbix plooth snerk wadder",      // 1 shared word → 0.25, below the threshold
                "glorbix zantrel quiffle mervane",  // 4 → 1.0
                "glorbix zantrel brindle yawp"));   // 2 → 0.5
        document("Draft", DocumentStatus.PROCESSING, List.of(QUERY));  // same text, but not READY
        document("Broken", DocumentStatus.FAILED, List.of(QUERY));
    }

    @AfterEach
    void tearDown() {
        embeddingModel.reset();
    }

    private long document(String title, DocumentStatus status, List<String> texts) {
        KnowledgeDocument document = new KnowledgeDocument(title, "doc.md", DocumentType.MARKDOWN, 100,
                UploadValidator.sha256(UUID.randomUUID().toString().getBytes()), texts.size(), testUsers.admin());
        if (status != DocumentStatus.UPLOADED) {
            document.startProcessing();
        }
        if (status == DocumentStatus.READY) {
            document.markReady("fake");
        } else if (status == DocumentStatus.FAILED) {
            document.markFailed("test");
        }
        long id = documents.saveAndFlush(document).getId();
        List<ChunkDraft> drafts = new java.util.ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            drafts.add(new ChunkDraft(i, null, texts.get(i), 4));
        }
        store.insert(id, drafts);
        List<StoredChunk> stored = store.findUnembedded(id, texts.size());
        store.saveEmbeddings(stored, stored.stream().map(c -> FakeEmbeddingModel.vectorOf(c.content())).toList());
        return id;
    }

    @Test
    void returnsTheNearestReadyChunksInOrderAndMarksTheRelevantOnes() {
        RetrievalService.Retrieval result = retrieval.retrieve(QUERY);

        assertThat(result.matches()).extracting(ChunkMatch::documentId).containsOnly(readyId);
        assertThat(result.matches()).extracting(ChunkMatch::chunkIndex).containsExactly(1, 2, 0);
        assertThat(result.matches()).extracting(ChunkMatch::similarity)
                .satisfiesExactly(s -> assertThat(s).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-5)),
                        s -> assertThat(s).isCloseTo(0.5, org.assertj.core.data.Offset.offset(1e-5)),
                        s -> assertThat(s).isCloseTo(0.25, org.assertj.core.data.Offset.offset(1e-5)));
        assertThat(result.relevant()).extracting(ChunkMatch::chunkIndex).containsExactly(1, 2);
        assertThat(result.topSimilarity()).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-5));
        assertThat(result.matches().getFirst().documentTitle()).isEqualTo("Glorbix guide");
        assertThat(embeddingModel.calls()).as("one query embedding").isEqualTo(1);
    }

    @Test
    void nothingAboveTheThresholdMeansNoContext() {
        RetrievalService strict = new RetrievalService(embeddings, store, new RagProperties(3, 0.99, 0.6));
        RetrievalService.Retrieval result = strict.retrieve("glorbix zantrel brindle yawp");

        assertThat(result.relevant()).as("best match is 1.0 only for its own text").hasSize(1);
        assertThat(strict.retrieve("glorbix nothing else matches").relevant()).isEmpty();
        assertThat(strict.retrieve("glorbix nothing else matches").matches()).isNotEmpty();
    }

    @Test
    void ticketQueryIsTheSubjectPlusTheLatestCustomerMessage() {
        assertThat(RetrievalService.ticketQuery(" Charged twice ", " I see two charges. "))
                .isEqualTo("Charged twice\n\nI see two charges.");
        assertThat(RetrievalService.ticketQuery("Charged twice", null)).isEqualTo("Charged twice");
        assertThatThrownBy(() -> retrieval.retrieve("  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> retrieval.retrieve(QUERY, 21)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void searchEndpointShowsHitsWithTheRelevanceFlag() throws Exception {
        mvc.perform(post("/api/v1/knowledge/search").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(testUsers.agent()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"" + QUERY + "\",\"k\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minSimilarity").value(0.3))
                .andExpect(jsonPath("$.results.length()").value(2))
                .andExpect(jsonPath("$.results[0].documentId").value(readyId))
                .andExpect(jsonPath("$.results[0].documentTitle").value("Glorbix guide"))
                .andExpect(jsonPath("$.results[0].chunkIndex").value(1))
                .andExpect(jsonPath("$.results[0].excerpt").value(QUERY))
                .andExpect(jsonPath("$.results[0].similarity").value(1.0))
                .andExpect(jsonPath("$.results[0].relevant").value(true))
                .andExpect(jsonPath("$.results[1].similarity").value(0.5));
        mvc.perform(post("/api/v1/knowledge/search").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(testUsers.admin()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"" + QUERY + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results.length()").value(3))
                .andExpect(jsonPath("$.results[2].relevant").value(false));
    }

    @Test
    void searchValidatesItsInputAndNeedsSignIn() throws Exception {
        String bearer = testUsers.bearer(testUsers.agent());
        for (String body : List.of("{\"query\":\"  \"}", "{\"query\":\"x\",\"k\":0}", "{\"query\":\"x\",\"k\":21}",
                "{\"query\":\"" + "a".repeat(RetrievalService.MAX_QUERY_CHARS + 1) + "\"}")) {
            mvc.perform(post("/api/v1/knowledge/search").header(HttpHeaders.AUTHORIZATION, bearer)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/v1/knowledge/search").contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"x\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(embeddingModel.calls()).isZero();
    }

    @Test
    void providerFailureIs503WithoutProviderDetails() throws Exception {
        embeddingModel.failNext(10, () -> new IllegalStateException("secret upstream detail"));

        mvc.perform(post("/api/v1/knowledge/search").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(testUsers.agent()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"" + QUERY + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("AI provider unavailable"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("secret"))));
        assertThatThrownBy(() -> retrieval.retrieve(QUERY)).isInstanceOf(EmbeddingFailedException.class);
    }

    @Test
    void longExcerptsAreShortened() {
        assertThat(KnowledgeSearchController.excerpt("a".repeat(500)))
                .hasSize(KnowledgeSearchController.EXCERPT_CHARS + 2).endsWith(" …");
        assertThat(KnowledgeSearchController.excerpt("short")).isEqualTo("short");
    }
}
