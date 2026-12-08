package com.aisupport.workspace.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.FakeEmbeddingModel;
import com.aisupport.workspace.support.TestUsers;
import com.aisupport.workspace.user.User;
import com.google.genai.errors.ApiException;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Tasks 5.3, 5.8 and 5.9 through the real security chain, database and async worker (with the fake model).
 * Not {@code @Transactional}: the worker only starts after the upload's transaction commits. Every test uses
 * unique content, so documents from other tests never collide.
 */
class KnowledgeIntegrationTests extends AbstractIntegrationTest {

    private static final String DOCUMENTS = "/api/v1/knowledge/documents";

    @Autowired private MockMvc mvc;
    @Autowired private TestUsers testUsers;
    @Autowired private FakeEmbeddingModel model;
    @Autowired private KnowledgeDocumentRepository documents;
    @Autowired private ChunkStore chunkStore;
    @Autowired private DocumentIngestionService ingestion;
    @Autowired private JdbcTemplate jdbc;

    private User admin;
    private User agent;

    @BeforeEach
    void setUp() {
        // Let earlier tests' background work finish, so it cannot consume this test's scripted model calls.
        await().atMost(Duration.ofSeconds(15)).until(() -> documents.findIdsByStatusIn(
                List.of(DocumentStatus.UPLOADED, DocumentStatus.PROCESSING)).isEmpty());
        model.reset();
        admin = testUsers.admin();
        agent = testUsers.agent();
    }

    private static String policy(int sentences) {
        return "Policy " + UUID.randomUUID() + ". " + IntStream.rangeClosed(1, sentences)
                .mapToObj(i -> "Rule " + i + " says a refund for order " + i + " is approved after checking the receipt.")
                .collect(Collectors.joining(" "));
    }

    private ResultActions upload(User user, String filename, byte[] content, String title) throws Exception {
        return mvc.perform(multipart(DOCUMENTS)
                .file(new MockMultipartFile("file", filename, "text/plain", content))
                .param("title", title)
                .header(HttpHeaders.AUTHORIZATION, testUsers.bearer(user)));
    }

    private long uploaded(String filename, byte[] content) throws Exception {
        String body = upload(admin, filename, content, "Refund policy").andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private KnowledgeDocument awaitStatus(long id, DocumentStatus expected) {
        await().atMost(Duration.ofSeconds(15)).until(() ->
                documents.findById(id).map(KnowledgeDocument::getStatus).orElse(null) == expected);
        return documents.findById(id).orElseThrow();
    }

    private List<String> auditActions(long id) {
        return jdbc.queryForList("SELECT action || ':' || actor_type FROM audit_logs WHERE entity_type = "
                + "'KNOWLEDGE_DOCUMENT' AND entity_id = ? ORDER BY id", String.class, id);
    }

    @Test
    void adminUploadIsAcceptedThenEmbeddedInTheBackground() throws Exception {
        byte[] content = policy(5).getBytes(StandardCharsets.UTF_8);

        String body = upload(admin, "refunds.md", content, "  Refund policy  ")
                .andExpect(status().isAccepted())
                .andExpect(header().string(HttpHeaders.LOCATION, org.hamcrest.Matchers.matchesPattern(DOCUMENTS + "/\\d+")))
                .andExpect(jsonPath("$.status").value("UPLOADED"))
                .andExpect(jsonPath("$.title").value("Refund policy"))
                .andExpect(jsonPath("$.originalFilename").value("refunds.md"))
                .andExpect(jsonPath("$.contentType").value("text/markdown"))
                .andExpect(jsonPath("$.sizeBytes").value(content.length))
                .andExpect(jsonPath("$.chunkCount").value(1))
                .andExpect(jsonPath("$.uploadedBy.fullName").value(admin.getFullName()))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();

        KnowledgeDocument ready = awaitStatus(id, DocumentStatus.READY);
        assertThat(ready.getEmbeddingModel()).isEqualTo("gemini-embedding-001");
        assertThat(ready.getErrorMessage()).isNull();

        StoredChunk chunk = chunkStore.findByDocument(id, org.springframework.data.domain.PageRequest.of(0, 10))
                .getContent().getFirst();
        assertThat(chunkStore.findEmbedding(chunk.id()))
                .as("each chunk gets the vector of its own text")
                .hasValueSatisfying(vector -> assertThat(vector).isEqualTo(FakeEmbeddingModel.vectorOf(chunk.content())));
        assertThat(auditActions(id)).containsExactly("DOCUMENT_UPLOADED:USER", "DOCUMENT_READY:SYSTEM");
    }

    @Test
    void pdfChunksKeepTheirPageNumbers() throws Exception {
        long id = uploaded("guide.pdf", PdfFixtures.pdf("Refunds " + UUID.randomUUID(), null, "Shipping is free."));
        awaitStatus(id, DocumentStatus.READY);

        mvc.perform(get(DOCUMENTS + "/" + id + "/chunks").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(agent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].chunkIndex").value(0))
                .andExpect(jsonPath("$.content[0].pageNumber").value(1))
                .andExpect(jsonPath("$.content[1].pageNumber").value(3))
                .andExpect(jsonPath("$.content[1].content").value("Shipping is free."))
                .andExpect(jsonPath("$.content[0].embedding").doesNotExist());
    }

    @Test
    void agentsCanReadButNotChange() throws Exception {
        long id = uploaded("refunds.txt", policy(2).getBytes(StandardCharsets.UTF_8));
        String bearer = testUsers.bearer(agent);

        upload(agent, "mine.txt", policy(1).getBytes(StandardCharsets.UTF_8), "Mine").andExpect(status().isForbidden());
        mvc.perform(post(DOCUMENTS + "/" + id + "/reprocess").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isForbidden());
        mvc.perform(delete(DOCUMENTS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get(DOCUMENTS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isOk());
        mvc.perform(get(DOCUMENTS).header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isOk());
        mvc.perform(get(DOCUMENTS)).andExpect(status().isUnauthorized());
        assertThat(documents.findById(id)).isPresent();
    }

    @Test
    void badUploadsAreRefusedAndNothingIsStored() throws Exception {
        long before = documents.count();
        byte[] content = policy(1).getBytes(StandardCharsets.UTF_8);
        uploaded("original.txt", content);

        upload(admin, "copy.md", content, "Copy").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("This file has already been uploaded"));
        upload(admin, "invoice.txt", new byte[] {'M', 'Z', 0, 0, 3}, "Exe").andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.detail").value("The file content does not match its .txt extension"));
        upload(admin, "notes.docx", content, "Word").andExpect(status().isUnsupportedMediaType());
        upload(admin, "scan.pdf", PdfFixtures.pdf((String) null), "Scan").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Scanned PDFs")));
        upload(admin, "big.txt", new byte[10 * 1024 * 1024 + 1], "Big").andExpect(status().isContentTooLarge());
        upload(admin, "blank.txt", policy(1).getBytes(StandardCharsets.UTF_8), " ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("title"));
        upload(admin, "long.txt", policy(1).getBytes(StandardCharsets.UTF_8), "t".repeat(201))
                .andExpect(status().isBadRequest());

        assertThat(documents.count()).isEqualTo(before + 1);
    }

    @Test
    void failedEmbeddingIsStoredSafelyAndReprocessResumesWhereItStopped() throws Exception {
        model.succeedNext(1);
        model.failNext(4, () -> new ApiException(429, "RESOURCE_EXHAUSTED", "quota details"));
        long id = uploaded("long.txt", policy(600).getBytes(StandardCharsets.UTF_8));  // about 22 chunks: 3 batches of 10

        KnowledgeDocument failed = awaitStatus(id, DocumentStatus.FAILED);
        assertThat(failed.getChunkCount()).isGreaterThan(20);
        assertThat(failed.getErrorMessage())
                .isEqualTo("The embedding provider rate limit or daily quota was exceeded (HTTP 429) after 4 attempts");
        assertThat(chunkStore.countEmbedded(id)).as("the first batch was kept").isEqualTo(10);
        mvc.perform(get(DOCUMENTS + "/" + id).header(HttpHeaders.AUTHORIZATION, testUsers.bearer(agent)))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.errorMessage").value(failed.getErrorMessage()));

        mvc.perform(post(DOCUMENTS + "/" + id + "/reprocess").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(admin)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("UPLOADED"))
                .andExpect(jsonPath("$.errorMessage").value(failed.getErrorMessage()));

        KnowledgeDocument ready = awaitStatus(id, DocumentStatus.READY);
        assertThat(ready.getErrorMessage()).isNull();
        assertThat(model.textsEmbedded()).as("no chunk was embedded twice").isEqualTo(ready.getChunkCount());
        assertThat(auditActions(id)).containsExactly("DOCUMENT_UPLOADED:USER", "DOCUMENT_FAILED:SYSTEM",
                "DOCUMENT_REPROCESSED:USER", "DOCUMENT_READY:SYSTEM");
        assertThat(jdbc.queryForObject("SELECT details->>'error' FROM audit_logs WHERE entity_id = ? AND action = "
                + "'DOCUMENT_FAILED'", String.class, id)).doesNotContain("quota details");
    }

    @Test
    void onlyFailedOrWaitingDocumentsCanBeReprocessed() throws Exception {
        long id = uploaded("refunds.txt", policy(1).getBytes(StandardCharsets.UTF_8));
        awaitStatus(id, DocumentStatus.READY);
        String bearer = testUsers.bearer(admin);

        mvc.perform(post(DOCUMENTS + "/" + id + "/reprocess").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isConflict());
        mvc.perform(post(DOCUMENTS + "/999999999/reprocess").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound());
    }

    @Test
    void deleteRemovesTheDocumentAndItsChunks() throws Exception {
        long id = uploaded("refunds.txt", policy(3).getBytes(StandardCharsets.UTF_8));
        awaitStatus(id, DocumentStatus.READY);
        String bearer = testUsers.bearer(admin);

        mvc.perform(delete(DOCUMENTS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isNoContent());

        mvc.perform(get(DOCUMENTS + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isNotFound());
        mvc.perform(get(DOCUMENTS + "/" + id + "/chunks").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM document_chunks WHERE document_id = ?", Integer.class, id))
                .isZero();
        assertThat(auditActions(id)).last().isEqualTo("DOCUMENT_DELETED:USER");
    }

    @Test
    void listFiltersByStatusAndTitle() throws Exception {
        String marker = "Shipping " + UUID.randomUUID();
        upload(admin, "a.txt", policy(1).getBytes(StandardCharsets.UTF_8), marker + " rules").andExpect(status().isAccepted());
        String bearer = testUsers.bearer(agent);

        mvc.perform(get(DOCUMENTS).param("q", marker.toUpperCase()).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].title").value(marker + " rules"));
        mvc.perform(get(DOCUMENTS).param("q", marker).param("status", "FAILED").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(DOCUMENTS).param("status", "BROKEN").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isBadRequest());
    }

    @Test
    void documentsInterruptedByARestartAreResumedAtStartup() throws Exception {
        long id = uploaded("refunds.txt", policy(3).getBytes(StandardCharsets.UTF_8));
        awaitStatus(id, DocumentStatus.READY);
        // What a restart in the middle of embedding leaves behind.
        jdbc.update("UPDATE knowledge_documents SET status = 'PROCESSING' WHERE id = ?", id);
        jdbc.update("UPDATE document_chunks SET embedding = NULL WHERE document_id = ?", id);

        ingestion.resumeInterrupted();

        awaitStatus(id, DocumentStatus.READY);
        assertThat(chunkStore.countEmbedded(id)).isEqualTo(documents.findById(id).orElseThrow().getChunkCount());
    }

    @Test
    void workerIgnoresADocumentThatWasDeleted() {
        ingestion.ingest(987654321L);

        assertThat(documents.findById(987654321L)).isEmpty();
        assertThat(model.calls()).isZero();
    }
}
