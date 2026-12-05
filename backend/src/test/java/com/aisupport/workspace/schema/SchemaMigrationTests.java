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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verifies that migrations V1–V4 apply to a fresh database and that the resulting schema matches DATABASE.md.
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
        assertThat(applied).containsExactly("1", "2", "3", "4");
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
                    "created_at timestamptz NOT NULL"));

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
                "ix_audit_logs_entity", "ix_audit_logs_actor", "ix_audit_logs_created_at");
    }

    private List<String> columnsOf(String table) {
        return jdbc.query("""
                SELECT column_name,
                       CASE data_type
                           WHEN 'character varying' THEN 'varchar(' || character_maximum_length || ')'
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
}
