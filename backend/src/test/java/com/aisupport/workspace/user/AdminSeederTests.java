package com.aisupport.workspace.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.aisupport.workspace.audit.AuditService;
import com.aisupport.workspace.config.SeedProperties;
import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

/** FR-USR-4 / task 3.7. Each test starts with no admin, inside its own rolled-back transaction. */
@Transactional
class AdminSeederTests extends AbstractIntegrationTest {

    private static final String EMAIL = "Seed.Admin@Demo.Local";
    private static final String PASSWORD = "seed-admin-password";

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AuditService auditService;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void noAdminsYet() {
        jdbc.update("DELETE FROM users WHERE role = 'ADMIN'");
    }

    private AdminSeeder seeder(String email, String password) {
        return new AdminSeeder(new SeedProperties(email, password, "Seed Admin"), users, passwordEncoder, auditService);
    }

    @Test
    void createsTheAdminOnceAndIsIdempotent() {
        AdminSeeder seeder = seeder(EMAIL, PASSWORD);

        assertThat(seeder.seedIfNeeded()).isEqualTo(AdminSeeder.Outcome.CREATED);
        assertThat(seeder.seedIfNeeded()).isEqualTo(AdminSeeder.Outcome.ADMIN_EXISTS);

        User admin = users.findByEmail("seed.admin@demo.local").orElseThrow();
        assertThat(admin.getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(admin.getFullName()).isEqualTo("Seed Admin");
        assertThat(passwordEncoder.matches(PASSWORD, admin.getPasswordHash())).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'ADMIN'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForMap(
                "SELECT actor_type, actor_user_id, details->>'seeded' AS seeded FROM audit_logs "
                        + "WHERE action = 'USER_CREATED' AND entity_id = ?", admin.getId()))
                .containsEntry("actor_type", "SYSTEM")
                .containsEntry("actor_user_id", null)
                .containsEntry("seeded", "true");
    }

    @Test
    void doesNothingWhenAnAdminAlreadyExists() {
        testUsers.admin();

        assertThat(seeder(EMAIL, PASSWORD).seedIfNeeded()).isEqualTo(AdminSeeder.Outcome.ADMIN_EXISTS);
        assertThat(users.findByEmail("seed.admin@demo.local")).isEmpty();
    }

    @Test
    void doesNothingWhenNotConfigured() {
        assertThat(seeder(null, null).seedIfNeeded()).isEqualTo(AdminSeeder.Outcome.NOT_CONFIGURED);
        assertThat(users.existsByRole(UserRole.ADMIN)).isFalse();
    }

    @Test
    void doesNotTakeOverAnExistingNonAdminAccount() {
        User agent = testUsers.agent();

        assertThat(seeder(agent.getEmail(), PASSWORD).seedIfNeeded()).isEqualTo(AdminSeeder.Outcome.EMAIL_TAKEN);
        assertThat(users.findByEmail(agent.getEmail()).orElseThrow().getRole()).isEqualTo(UserRole.SUPPORT_AGENT);
    }
}
