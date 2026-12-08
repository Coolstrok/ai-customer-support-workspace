package com.aisupport.workspace.user;

import java.util.Map;

import com.aisupport.workspace.audit.ActorType;
import com.aisupport.workspace.audit.AuditAction;
import com.aisupport.workspace.audit.AuditService;
import com.aisupport.workspace.common.EmailAddresses;
import com.aisupport.workspace.config.SeedProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the first admin at startup from {@code SEED_ADMIN_*} when no admin exists (FR-USR-4). Idempotent:
 * once any admin exists, it does nothing, so the variables can stay set (or be removed) after the first deploy.
 */
@Component
@Order(1) // before the demo data, which may rely on an admin existing
@Transactional
public class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

    public enum Outcome { CREATED, ADMIN_EXISTS, NOT_CONFIGURED, EMAIL_TAKEN }

    private final SeedProperties properties;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    public AdminSeeder(SeedProperties properties, UserRepository users, PasswordEncoder passwordEncoder,
                       AuditService auditService) {
        this.properties = properties;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    @Override
    public void run(ApplicationArguments args) {
        seedIfNeeded();
    }

    public Outcome seedIfNeeded() {
        boolean adminExists = users.existsByRole(UserRole.ADMIN);
        if (!properties.enabled()) {
            if (!adminExists) {
                log.warn("No admin account exists and SEED_ADMIN_EMAIL/SEED_ADMIN_PASSWORD are not set: "
                        + "nobody can manage users until an admin is seeded");
            }
            return Outcome.NOT_CONFIGURED;
        }
        if (adminExists) {
            return Outcome.ADMIN_EXISTS;
        }
        String email = EmailAddresses.normalize(properties.adminEmail());
        if (users.existsByEmail(email)) {
            log.error("Cannot seed admin: {} already belongs to a non-admin user", email);
            return Outcome.EMAIL_TAKEN;
        }
        User admin = users.save(new User(email, passwordEncoder.encode(properties.adminPassword()),
                properties.adminFullName(), UserRole.ADMIN));
        auditService.recordAs(ActorType.SYSTEM, null, AuditAction.USER_CREATED, "USER", admin.getId(),
                Map.of("email", email, "role", UserRole.ADMIN.name(), "seeded", true));
        log.info("Seeded admin account {}", email);
        return Outcome.CREATED;
    }
}
