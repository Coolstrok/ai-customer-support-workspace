package com.aisupport.workspace.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.aisupport.workspace.audit.ActorType;
import com.aisupport.workspace.audit.AuditLog;
import com.aisupport.workspace.audit.AuditLogRepository;
import com.aisupport.workspace.customer.Customer;
import com.aisupport.workspace.customer.CustomerRepository;
import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.ticket.ClassificationStatus;
import com.aisupport.workspace.ticket.MessageType;
import com.aisupport.workspace.ticket.Ticket;
import com.aisupport.workspace.ticket.TicketCategory;
import com.aisupport.workspace.ticket.TicketMessage;
import com.aisupport.workspace.ticket.TicketMessageRepository;
import com.aisupport.workspace.ticket.TicketPriority;
import com.aisupport.workspace.ticket.TicketRepository;
import com.aisupport.workspace.ticket.TicketStatus;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRepository;
import com.aisupport.workspace.user.UserRole;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Round-trips every entity through its repository against the real schema. The context itself only starts if
 * Hibernate's {@code ddl-auto=validate} accepts every entity mapping against the Flyway migrations.
 * Each test flushes and clears the persistence context before reading, so values really come from the database.
 */
@Transactional
class RepositorySmokeTests extends AbstractIntegrationTest {

    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private CustomerRepository customers;
    @Autowired private TicketRepository tickets;
    @Autowired private TicketMessageRepository messages;
    @Autowired private AuditLogRepository auditLogs;

    @Test
    void savesUserWithNormalizedEmailDefaultsAndAuditTimestamps() {
        User saved = users.save(new User("  Alex.Agent@Demo.Local ", "hash", "Alex Agent", UserRole.SUPPORT_AGENT));
        flushAndClear();

        User loaded = users.findByEmail("alex.agent@demo.local").orElseThrow();
        assertThat(loaded.getId()).isEqualTo(saved.getId());
        assertThat(loaded.getRole()).isEqualTo(UserRole.SUPPORT_AGENT);
        assertThat(loaded.isActive()).isTrue();
        assertThat(loaded.getTokenVersion()).isZero();
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
        assertThat(users.existsByRole(UserRole.SUPPORT_AGENT)).isTrue();
    }

    @Test
    void roleChangeAndDeactivationRevokeTokensAndRefreshUpdatedAt() throws InterruptedException {
        User user = users.save(new User("admin@demo.local", "hash", "Ada Admin", UserRole.ADMIN));
        flushAndClear();
        Instant firstUpdate = users.findById(user.getId()).orElseThrow().getUpdatedAt();
        Thread.sleep(5); // make sure the clock moves past the insert timestamp

        User loaded = users.findById(user.getId()).orElseThrow();
        loaded.changeRole(UserRole.SUPPORT_AGENT);
        loaded.deactivate();
        flushAndClear();

        User reloaded = users.findById(user.getId()).orElseThrow();
        assertThat(reloaded.getRole()).isEqualTo(UserRole.SUPPORT_AGENT);
        assertThat(reloaded.isActive()).isFalse();
        assertThat(reloaded.getTokenVersion()).isEqualTo(2);
        assertThat(reloaded.getUpdatedAt()).isAfter(firstUpdate);
    }

    @Test
    void savesTicketWithRelationsDefaultsAndOptimisticLockVersion() {
        User agent = users.save(new User("agent@demo.local", "hash", "Alex Agent", UserRole.SUPPORT_AGENT));
        Customer customer = new Customer("Dana Lee", "Dana@Example.com");
        customer.setCompany("Acme");
        customers.save(customer);
        Ticket ticket = tickets.save(new Ticket(customer, "Charged twice for October", agent));
        flushAndClear();

        Ticket loaded = tickets.findById(ticket.getId()).orElseThrow();
        assertThat(loaded.getStatus()).isEqualTo(TicketStatus.OPEN);
        assertThat(loaded.getPriority()).isEqualTo(TicketPriority.MEDIUM);
        assertThat(loaded.getCategory()).isEqualTo(TicketCategory.GENERAL);
        assertThat(loaded.getClassificationStatus()).isEqualTo(ClassificationStatus.PENDING);
        assertThat(loaded.getCustomer().getEmail()).isEqualTo("dana@example.com");
        assertThat(loaded.getCreatedBy().getId()).isEqualTo(agent.getId());
        assertThat(loaded.getAssignedTo()).isNull();
        assertThat(loaded.getVersion()).isZero();

        loaded.recordAiSuggestion(TicketCategory.BILLING, TicketPriority.HIGH, new BigDecimal("0.910"),
                "Customer reports duplicate charge", "classify-v1");
        loaded.setCategory(TicketCategory.BILLING);
        loaded.setPriority(TicketPriority.HIGH);
        loaded.setClassificationStatus(ClassificationStatus.COMPLETED);
        loaded.setAssignedTo(loaded.getCreatedBy());
        flushAndClear();

        Ticket reloaded = tickets.findById(ticket.getId()).orElseThrow();
        assertThat(reloaded.getAiCategory()).isEqualTo(TicketCategory.BILLING);
        assertThat(reloaded.getAiConfidence()).isEqualByComparingTo("0.91");
        assertThat(reloaded.getClassificationPromptVersion()).isEqualTo("classify-v1");
        assertThat(reloaded.getAssignedTo().getId()).isEqualTo(agent.getId());
        assertThat(reloaded.getVersion()).isEqualTo(1);
    }

    @Test
    void returnsTheThreadOldestFirstWithMessageTypes() {
        User agent = users.save(new User("agent@demo.local", "hash", "Alex Agent", UserRole.SUPPORT_AGENT));
        Ticket ticket = tickets.save(new Ticket(customers.save(new Customer("Dana Lee", "dana@example.com")),
                "Charged twice", agent));
        messages.save(TicketMessage.fromCustomer(ticket, "I was charged twice."));
        messages.save(TicketMessage.internalNote(ticket, agent, "Checking with billing."));
        messages.save(TicketMessage.approvedReply(ticket, agent, "We've refunded the duplicate charge.", null));
        flushAndClear();

        var thread = messages.findByTicketIdOrderByCreatedAtAscIdAsc(ticket.getId());
        assertThat(thread).extracting(TicketMessage::getType)
                .containsExactly(MessageType.CUSTOMER, MessageType.INTERNAL_NOTE, MessageType.AGENT_REPLY);
        assertThat(thread.get(0).getAuthor()).isNull();
        assertThat(thread.get(2).getAuthor().getId()).isEqualTo(agent.getId());
    }

    @Test
    void storesAuditDetailsAsJsonb() {
        AuditLog saved = auditLogs.save(new AuditLog(ActorType.SYSTEM, null, "TICKET_ASSIGNED", "TICKET", 42L,
                "{\"reason\": \"fewest open tickets\", \"assigneeId\": 2}", "203.0.113.7"));
        flushAndClear();

        AuditLog loaded = auditLogs.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getActorType()).isEqualTo(ActorType.SYSTEM);
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getDetails()).contains("fewest open tickets");
        // Stored as real jsonb, so it can be queried with JSON operators.
        String reason = jdbc.queryForObject(
                "SELECT details ->> 'reason' FROM audit_logs WHERE id = ?", String.class, saved.getId());
        assertThat(reason).isEqualTo("fewest open tickets");
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }
}
