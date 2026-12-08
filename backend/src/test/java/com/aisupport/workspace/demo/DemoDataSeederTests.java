package com.aisupport.workspace.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.List;

import com.aisupport.workspace.config.DemoProperties;
import com.aisupport.workspace.customer.CustomerRepository;
import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.ticket.TicketMessageRepository;
import com.aisupport.workspace.ticket.TicketRepository;
import com.aisupport.workspace.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

/** Task 4.11: demo data is created once, obeys the state machine, and is idempotent. */
@Transactional
class DemoDataSeederTests extends AbstractIntegrationTest {

    @Autowired private UserRepository users;
    @Autowired private CustomerRepository customers;
    @Autowired private TicketRepository tickets;
    @Autowired private TicketMessageRepository messages;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbc;

    private DemoDataSeeder seeder(boolean enabled) {
        return new DemoDataSeeder(new DemoProperties(enabled, enabled ? "demo-agent-password" : null), users,
                customers, tickets, messages, passwordEncoder, Clock.systemUTC());
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    @Test
    void createsTheDemoSetOnceAndThenDoesNothing() {
        int usersBefore = count("SELECT count(*) FROM users");
        int ticketsBefore = count("SELECT count(*) FROM tickets");

        assertThat(seeder(true).seedIfEnabled()).isTrue();
        tickets.flush();
        assertThat(count("SELECT count(*) FROM users")).isEqualTo(usersBefore + 2);
        assertThat(count("SELECT count(*) FROM customers WHERE email LIKE '%@example.com' "
                + "AND email IN ('dana.lee@example.com', 'hannah.cohen@example.com')")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM tickets")).isEqualTo(ticketsBefore + 20);

        assertThat(seeder(true).seedIfEnabled()).isFalse();
        tickets.flush();
        assertThat(count("SELECT count(*) FROM tickets")).isEqualTo(ticketsBefore + 20);
    }

    @Test
    void demoTicketsCoverEveryStatusAndAreConsistent() {
        seeder(true).seedIfEnabled();
        tickets.flush();

        List<String> statuses = jdbc.queryForList("SELECT DISTINCT t.status FROM tickets t JOIN customers c "
                + "ON c.id = t.customer_id WHERE c.email LIKE '%@example.com' AND t.classification_prompt_version = "
                + "'demo-seed'", String.class);
        assertThat(statuses).containsExactlyInAnyOrder("OPEN", "IN_PROGRESS", "WAITING_ON_CUSTOMER", "ESCALATED",
                "RESOLVED", "CLOSED");
        assertThat(count("SELECT count(*) FROM tickets WHERE classification_prompt_version = 'demo-seed' "
                + "AND status IN ('RESOLVED', 'CLOSED') AND resolved_at IS NULL")).isZero();
        assertThat(count("SELECT count(*) FROM tickets WHERE classification_prompt_version = 'demo-seed' "
                + "AND status = 'ESCALATED' AND escalation_reason IS NULL")).isZero();
        assertThat(count("SELECT count(*) FROM tickets t WHERE classification_prompt_version = 'demo-seed' "
                + "AND NOT EXISTS (SELECT 1 FROM ticket_messages m WHERE m.ticket_id = t.id AND m.type = 'CUSTOMER')"))
                .isZero();
    }

    @Test
    void disabledMeansNothing() {
        assertThat(seeder(false).seedIfEnabled()).isFalse();
        assertThat(users.existsByEmail(DemoDataSeeder.MARKER_AGENT_EMAIL)).isFalse();
    }
}
