package com.aisupport.workspace.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aisupport.workspace.support.AbstractIntegrationTest;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verifies that migrations V1–V6 apply to a fresh database and that the resulting schema matches DATABASE.md.
 * Each test runs in a transaction that is rolled back, so tests don't see each other's rows.
 */
@Transactional
class SchemaMigrationTests extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    // ---------------------------------------------------------------- migrations

    @Test
    void appliesAllMigrationsInOrder() {
        List<String> applied = java.util.Arrays.stream(flyway.info().applied())
                .filter(info -> info.getState().isApplied() && !info.getState().isFailed())
                .map(MigrationInfo::getVersion)
                .map(Object::toString)
                .toList();
        assertThat(applied).containsExactly("1", "2", "3", "4", "5", "6");
    }

    @Test
    void enablesPgvector() {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM pg_extension WHERE extname = 'vector'", Integer.class);
        assertThat(count).isEqualTo(1);
    }

    // ---------------------------------------------------------------- columns match DATABASE.md

    private static final Map<String, List<String>> EXPECTED_COLUMNS = Map.of(
            "users", List.of(
                    "id bigint NOT NULL",
                    "email varchar(255) NOT NULL",
                    "password_hash varchar(100) NOT NULL",
                    "full_name varchar(120) NOT NULL",
                    "role varchar(20) NOT NULL",
                    "active boolean NOT NULL",
                    "token_version integer NOT NULL",
                    "created_at timestamptz NOT NULL",
                    "updated_at timestamptz NOT NULL"),
            "customers", List.of(
                    "id bigint NOT NULL",
                    "name varchar(120) NOT NULL",
                    "email varchar(255) NOT NULL",
                    "company varchar(120) NULL",
                    "phone varchar(40) NULL",
                    "created_at timestamptz NOT NULL",
                    "updated_at timestamptz NOT NULL"),
            "tickets", List.of(
                    "id bigint NOT NULL",
                    "customer_id bigint NOT NULL",
                    "subject varchar(200) NOT NULL",
                    "status varchar(30) NOT NULL",
                    "priority varchar(10) NOT NULL",
                    "category varchar(20) NOT NULL",
                    "assigned_to_id bigint NULL",
                    "created_by_id bigint NOT NULL",
                    "classification_status varchar(20) NOT NULL",
                    "ai_category varchar(20) NULL",
                    "ai_priority varchar(10) NULL",
                    "ai_confidence numeric(4,3) NULL",
                    "ai_rationale varchar(500) NULL",
                    "classification_prompt_version varchar(30) NULL",
                    "escalation_reason varchar(300) NULL",
                    "version bigint NOT NULL",
                    "created_at timestamptz NOT NULL",
                    "updated_at timestamptz NOT NULL",
                    "resolved_at timestamptz NULL"),
            "ticket_messages", List.of(
                    "id bigint NOT NULL",
                    "ticket_id bigint NOT NULL",
                    "type varchar(20) NOT NULL",
                    "author_user_id bigint NULL",
                    "body text NOT NULL",
                    "draft_id bigint NULL",
                    "created_at timestamptz NOT NULL"),
            "audit_logs", List.of(
                    "id bigint NOT NULL",
                    "actor_user_id bigint NULL",
                    "actor_type varchar(10) NOT NULL",
                    "action varchar(50) NOT NULL",
                    "entity_type varchar(30) NOT NULL",
                    "entity_id bigint NULL",
                    "details jsonb NULL",
                    "ip_address varchar(45) NULL",
                    "created_at timestamptz NOT NULL"),
            "knowledge_documents", List.of(
                    "id bigint NOT NULL",
                    "title varchar(200) NOT NULL",
                    "original_filename varchar(255) NOT NULL",
                    "content_type varchar(100) NOT NULL",
                    "size_bytes bigint NOT NULL",
                    "checksum_sha256 char(64) NOT NULL",
                    "status varchar(20) NOT NULL",
                    "error_message varchar(1000) NULL",
                    "chunk_count integer NOT NULL",
                    "embedding_model varchar(100) NULL",
                    "uploaded_by_id bigint NOT NULL",
                    "created_at timestamptz NOT NULL",
                    "updated_at timestamptz NOT NULL"),
            "document_chunks", List.of(
                    "id bigint NOT NULL",
                    "document_id bigint NOT NULL",
                    "chunk_index integer NOT NULL",
                    "page_number integer NULL",
                    "content text NOT NULL",
                    "token_count integer NOT NULL",
                    "embedding vector(768) NULL",
                    "created_at timestamptz NOT NULL"),
            "ai_drafts", List.of(
                    "id bigint NOT NULL",
                    "ticket_id bigint NOT NULL",
                    "status varchar(25) NOT NULL",
                    "ai_original_content text NULL",
                    "final_content text NULL",
                    "edited boolean NOT NULL",
                    "human_authored boolean NOT NULL",
                    "confidence numeric(4,3) NULL",
                    "retrieval_top_similarity numeric(4,3) NULL",
                    "model_name varchar(100) NULL",
                    "prompt_version varchar(30) NULL",
                    "latency_ms integer NULL",
                    "error_message varchar(1000) NULL",
                    "rejection_reason varchar(500) NULL",
                    "requested_by_id bigint NOT NULL",
                    "reviewed_by_id bigint NULL",
                    "reviewed_at timestamptz NULL",
                    "version bigint NOT NULL",
                    "created_at timestamptz NOT NULL",
                    "updated_at timestamptz NOT NULL"),
            "draft_citations", List.of(
                    "id bigint NOT NULL",
                    "draft_id bigint NOT NULL",
                    "chunk_id bigint NULL",
                    "document_id bigint NULL",
                    "document_title varchar(200) NOT NULL",
                    "chunk_index integer NOT NULL",
                    "page_number integer NULL",
                    "excerpt text NOT NULL",
                    "similarity numeric(4,3) NOT NULL",
                    "rank integer NOT NULL"));

    @Test
    void tablesHaveTheDocumentedColumns() {
        EXPECTED_COLUMNS.forEach((table, expected) ->
                assertThat(columnsOf(table)).as("columns of %s", table).containsExactlyElementsOf(expected));
    }

    @Test
    void createsTheDocumentedIndexes() {
        List<String> indexes = jdbc.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'public'", String.class);
        assertThat(indexes).contains(
                "uq_users_email", "uq_customers_email",
                "ix_customers_name_lower", "ix_customers_company_lower",
                "ix_tickets_status", "ix_tickets_assignee_status", "ix_tickets_customer", "ix_tickets_created_at",
                "ix_ticket_messages_ticket_created",
                "ix_audit_logs_entity", "ix_audit_logs_actor", "ix_audit_logs_created_at",
                "uq_knowledge_documents_checksum", "ix_knowledge_documents_created_at",
                "uq_document_chunks_document_index", "ix_document_chunks_embedding",
                "ix_ai_drafts_ticket_created", "uq_ai_drafts_open_per_ticket", "uq_draft_citations_rank",
                "ix_draft_citations_chunk");
    }

    @Test
    void chunkEmbeddingsHaveAnHnswCosineIndex() {
        assertThat(jdbc.queryForObject("SELECT indexdef FROM pg_indexes WHERE indexname = 'ix_document_chunks_embedding'",
                String.class)).contains("USING hnsw (embedding vector_cosine_ops)");
    }

    private List<String> columnsOf(String table) {
        return jdbc.query("""
                SELECT column_name,
                       CASE data_type
                           WHEN 'character varying' THEN 'varchar(' || character_maximum_length || ')'
                           WHEN 'character' THEN 'char(' || character_maximum_length || ')'
                           WHEN 'USER-DEFINED' THEN (SELECT format_type(a.atttypid, a.atttypmod) FROM pg_attribute a
                               WHERE a.attrelid = ('public.' || table_name)::regclass AND a.attname = column_name)
                           WHEN 'numeric' THEN 'numeric(' || numeric_precision || ',' || numeric_scale || ')'
                           WHEN 'timestamp with time zone' THEN 'timestamptz'
                           ELSE data_type
                       END AS type,
                       is_nullable
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = ?
                ORDER BY ordinal_position
                """,
                (rs, i) -> rs.getString(1) + " " + rs.getString(2) + " "
                        + ("YES".equals(rs.getString(3)) ? "NULL" : "NOT NULL"),
                table);
    }

    // ---------------------------------------------------------------- users

    @Test
    void userDefaultsToActiveWithTokenVersionZero() {
        long id = insertUser("agent@demo.local", "SUPPORT_AGENT");
        Map<String, Object> row = jdbc.queryForMap("SELECT active, token_version FROM users WHERE id = ?", id);
        assertThat(row).containsEntry("active", true).containsEntry("token_version", 0);
    }

    @Test
    void rejectsUnknownRole() {
        assertThatThrownBy(() -> insertUser("x@demo.local", "CUSTOMER"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_users_role");
    }

    @Test
    void rejectsUpperCaseUserEmail() {
        assertThatThrownBy(() -> insertUser("Agent@Demo.local", "SUPPORT_AGENT"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_users_email_lower");
    }

    @Test
    void rejectsDuplicateUserEmail() {
        insertUser("dup@demo.local", "ADMIN");
        assertThatThrownBy(() -> insertUser("dup@demo.local", "SUPPORT_AGENT"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_users_email");
    }

    // ---------------------------------------------------------------- customers

    @Test
    void rejectsDuplicateCustomerEmail() {
        insertCustomer("dana@example.com");
        assertThatThrownBy(() -> insertCustomer("dana@example.com"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_customers_email");
    }

    @Test
    void rejectsUpperCaseCustomerEmail() {
        assertThatThrownBy(() -> insertCustomer("Dana@Example.com"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_customers_email_lower");
    }

    // ---------------------------------------------------------------- tickets

    @Test
    void newTicketGetsDocumentedDefaults() {
        long ticketId = insertTicket(insertCustomer("c@example.com"), insertUser("a@demo.local", "SUPPORT_AGENT"));
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, priority, category, classification_status, version FROM tickets WHERE id = ?",
                ticketId);
        assertThat(row)
                .containsEntry("status", "OPEN")
                .containsEntry("priority", "MEDIUM")
                .containsEntry("category", "GENERAL")
                .containsEntry("classification_status", "PENDING")
                .containsEntry("version", 0L);
    }

    @Test
    void rejectsUnknownTicketStatus() {
        long ticketId = insertTicket(insertCustomer("c@example.com"), insertUser("a@demo.local", "SUPPORT_AGENT"));
        assertThatThrownBy(() -> jdbc.update("UPDATE tickets SET status = 'DONE' WHERE id = ?", ticketId))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_tickets_status");
    }

    @Test
    void rejectsAiConfidenceAboveOne() {
        long ticketId = insertTicket(insertCustomer("c@example.com"), insertUser("a@demo.local", "SUPPORT_AGENT"));
        assertThatThrownBy(() -> jdbc.update("UPDATE tickets SET ai_confidence = 1.5 WHERE id = ?", ticketId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsTicketForMissingCustomer() {
        long userId = insertUser("a@demo.local", "SUPPORT_AGENT");
        assertThatThrownBy(() -> insertTicket(999_999L, userId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------------------------------------------------------------- ticket messages

    @Test
    void deletingATicketDeletesItsMessages() {
        long ticketId = insertTicket(insertCustomer("c@example.com"), insertUser("a@demo.local", "SUPPORT_AGENT"));
        jdbc.update("INSERT INTO ticket_messages (ticket_id, type, body) VALUES (?, 'CUSTOMER', 'Hello')", ticketId);

        jdbc.update("DELETE FROM tickets WHERE id = ?", ticketId);

        Integer remaining = jdbc.queryForObject(
                "SELECT count(*) FROM ticket_messages WHERE ticket_id = ?", Integer.class, ticketId);
        assertThat(remaining).isZero();
    }

    @Test
    void rejectsUnknownMessageType() {
        long ticketId = insertTicket(insertCustomer("c@example.com"), insertUser("a@demo.local", "SUPPORT_AGENT"));
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO ticket_messages (ticket_id, type, body) VALUES (?, 'EMAIL', 'Hi')", ticketId))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_ticket_messages_type");
    }

    // ---------------------------------------------------------------- audit logs

    @Test
    void storesSystemAuditEntryWithJsonDetails() {
        jdbc.update("""
                INSERT INTO audit_logs (actor_type, action, entity_type, entity_id, details)
                VALUES ('SYSTEM', 'TICKET_ASSIGNED', 'TICKET', 1, '{"reason": "fewest open tickets"}'::jsonb)
                """);
        String reason = jdbc.queryForObject(
                "SELECT details ->> 'reason' FROM audit_logs WHERE action = 'TICKET_ASSIGNED'", String.class);
        assertThat(reason).isEqualTo("fewest open tickets");
    }

    @Test
    void rejectsUnknownActorType() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO audit_logs (actor_type, action, entity_type) VALUES ('BOT', 'X', 'TICKET')"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_audit_logs_actor_type");
    }

    // ---------------------------------------------------------------- AI drafts

    private long insertDraft(long ticketId, long userId, String status) {
        return jdbc.queryForObject("INSERT INTO ai_drafts (ticket_id, status, requested_by_id) VALUES (?, ?, ?) "
                + "RETURNING id", Long.class, ticketId, status, userId);
    }

    @Test
    void aTicketHasAtMostOneOpenDraft() {
        long userId = insertUser("a@demo.local", "SUPPORT_AGENT");
        long ticketId = insertTicket(insertCustomer("c@example.com"), userId);
        insertDraft(ticketId, userId, "SUPERSEDED");
        insertDraft(ticketId, userId, "FAILED");
        insertDraft(ticketId, userId, "DRAFT");
        long other = insertTicket(insertCustomer("d@example.com"), userId);
        insertDraft(other, userId, "INSUFFICIENT_CONTEXT");  // another ticket is unaffected

        // Last: a failed statement aborts the rest of the transaction in PostgreSQL.
        assertThatThrownBy(() -> insertDraft(ticketId, userId, "INSUFFICIENT_CONTEXT"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_ai_drafts_open_per_ticket");
    }

    @Test
    void rejectsUnknownDraftStatus() {
        long userId = insertUser("a@demo.local", "SUPPORT_AGENT");
        long ticketId = insertTicket(insertCustomer("c@example.com"), userId);
        assertThatThrownBy(() -> insertDraft(ticketId, userId, "SENT"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_ai_drafts_status");
    }

    @Test
    void rejectsDraftConfidenceAboveOne() {
        long userId = insertUser("a@demo.local", "SUPPORT_AGENT");
        long ticketId = insertTicket(insertCustomer("c@example.com"), userId);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO ai_drafts (ticket_id, status, requested_by_id, confidence) "
                + "VALUES (?, 'DRAFT', ?, 1.5)", ticketId, userId))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_ai_drafts_confidence");
    }

    @Test
    void citationsKeepTheirSnapshotWhenTheDocumentIsDeleted() {
        long userId = insertUser("a@demo.local", "SUPPORT_AGENT");
        long draftId = insertDraft(insertTicket(insertCustomer("c@example.com"), userId), userId, "DRAFT");
        long documentId = insertDocument("c".repeat(64));
        long chunkId = jdbc.queryForObject("INSERT INTO document_chunks (document_id, chunk_index, content, token_count) "
                + "VALUES (?, 0, 'Refunds take five days.', 5) RETURNING id", Long.class, documentId);
        jdbc.update("INSERT INTO draft_citations (draft_id, chunk_id, document_id, document_title, chunk_index, excerpt, "
                + "similarity, rank) VALUES (?, ?, ?, 'Refunds', 0, 'Refunds take five days.', 0.812, 1)",
                draftId, chunkId, documentId);

        jdbc.update("DELETE FROM knowledge_documents WHERE id = ?", documentId);

        Map<String, Object> citation = jdbc.queryForMap(
                "SELECT chunk_id, document_id, document_title FROM draft_citations WHERE draft_id = ?", draftId);
        assertThat(citation.get("chunk_id")).isNull();
        assertThat(citation.get("document_id")).isEqualTo(documentId);
        assertThat(citation.get("document_title")).isEqualTo("Refunds");
    }

    @Test
    void messagesCanOnlyPointToAnExistingDraft() {
        long ticketId = insertTicket(insertCustomer("c@example.com"), insertUser("a@demo.local", "SUPPORT_AGENT"));
        assertThatThrownBy(() -> jdbc.update("INSERT INTO ticket_messages (ticket_id, type, body, draft_id) "
                + "VALUES (?, 'AGENT_REPLY', 'Hi', 999999)", ticketId))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("fk_ticket_messages_draft");
    }

    // ---------------------------------------------------------------- helpers

    private long insertUser(String email, String role) {
        return jdbc.queryForObject("""
                INSERT INTO users (email, password_hash, full_name, role)
                VALUES (?, 'not-a-real-hash', 'Test User', ?) RETURNING id
                """, Long.class, email, role);
    }

    private long insertCustomer(String email) {
        return jdbc.queryForObject(
                "INSERT INTO customers (name, email) VALUES ('Test Customer', ?) RETURNING id", Long.class, email);
    }

    private long insertTicket(long customerId, long createdById) {
        return jdbc.queryForObject("""
                INSERT INTO tickets (customer_id, subject, created_by_id)
                VALUES (?, 'Charged twice', ?) RETURNING id
                """, Long.class, customerId, createdById);
    }

    // ---------------------------------------------------------------- knowledge base

    private long insertDocument(String checksum) {
        long userId = jdbc.queryForObject("INSERT INTO users (email, password_hash, full_name, role) "
                + "VALUES ('kb-' || gen_random_uuid() || '@test.local', 'x', 'Admin', 'ADMIN') RETURNING id", Long.class);
        return jdbc.queryForObject("INSERT INTO knowledge_documents (title, original_filename, content_type, size_bytes, "
                + "checksum_sha256, uploaded_by_id) VALUES ('Refunds', 'refunds.md', 'text/markdown', 10, ?, ?) "
                + "RETURNING id", Long.class, checksum, userId);
    }

    @Test
    void newDocumentIsUploadedWithNoChunks() {
        long id = insertDocument("a".repeat(64));

        assertThat(jdbc.queryForMap("SELECT status, chunk_count FROM knowledge_documents WHERE id = ?", id))
                .containsEntry("status", "UPLOADED").containsEntry("chunk_count", 0);
    }

    @Test
    void rejectsDuplicateChecksum() {
        insertDocument("b".repeat(64));

        assertThatThrownBy(() -> insertDocument("b".repeat(64))).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsChecksumThatIsNotLowercaseHex() {
        assertThatThrownBy(() -> insertDocument("B".repeat(64))).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsVectorsOfTheWrongSize() {
        long id = insertDocument("c".repeat(64));

        assertThatThrownBy(() -> jdbc.update("INSERT INTO document_chunks (document_id, chunk_index, content, "
                + "token_count, embedding) VALUES (?, 0, 'x', 1, '[1,2,3]')", id))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("expected 768 dimensions");
    }

    @Test
    void deletingADocumentDeletesItsChunks() {
        long id = insertDocument("d".repeat(64));
        jdbc.update("INSERT INTO document_chunks (document_id, chunk_index, content, token_count) VALUES (?, 0, 'x', 1)", id);

        jdbc.update("DELETE FROM knowledge_documents WHERE id = ?", id);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM document_chunks WHERE document_id = ?", Integer.class, id))
                .isZero();
    }
}
