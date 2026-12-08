package com.aisupport.workspace.config;

import java.nio.charset.StandardCharsets;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The first admin account ({@code app.seed.*}, from {@code SEED_ADMIN_EMAIL} and {@code SEED_ADMIN_PASSWORD}),
 * created at startup only when no admin exists (FR-USR-4). Both unset means "don't seed". Setting only one,
 * or a password outside 12 characters to 72 bytes (BCrypt's limit), stops startup.
 */
@ConfigurationProperties("app.seed")
public record SeedProperties(String adminEmail, String adminPassword, @DefaultValue("Administrator") String adminFullName) {

    static final int MIN_PASSWORD_LENGTH = 12;
    static final int MAX_PASSWORD_BYTES = 72;

    public SeedProperties {
        adminEmail = blankToNull(adminEmail);
        adminPassword = blankToNull(adminPassword);
        if ((adminEmail == null) != (adminPassword == null)) {
            throw new IllegalArgumentException("SEED_ADMIN_EMAIL and SEED_ADMIN_PASSWORD must be set together");
        }
        if (adminEmail != null && !adminEmail.contains("@")) {
            throw new IllegalArgumentException("SEED_ADMIN_EMAIL is not an email address");
        }
        if (adminPassword != null && (adminPassword.length() < MIN_PASSWORD_LENGTH
                || adminPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES)) {
            throw new IllegalArgumentException("SEED_ADMIN_PASSWORD must be at least " + MIN_PASSWORD_LENGTH
                    + " characters and at most " + MAX_PASSWORD_BYTES + " bytes");
        }
    }

    public boolean enabled() {
        return adminEmail != null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() || value.startsWith("${") ? null : value.strip();
    }

    @Override
    public String toString() {
        return "SeedProperties[adminEmail=" + adminEmail + ", adminPassword=***, adminFullName=" + adminFullName + "]";
    }
}
