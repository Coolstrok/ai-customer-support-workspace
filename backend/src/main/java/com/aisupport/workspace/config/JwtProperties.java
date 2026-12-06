package com.aisupport.workspace.config;

import java.time.Duration;
import java.util.Base64;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * JWT signing settings ({@code app.jwt.*}, from {@code JWT_SECRET} and {@code JWT_EXPIRATION_MINUTES}).
 * Used by the token service in Phase 3. The app refuses to start with a missing or weak secret.
 *
 * @param secret     base64-encoded HMAC key of at least 32 bytes (256 bits), as HS256 requires
 * @param expiration token lifetime, between 1 minute and 24 hours
 */
@Validated
@ConfigurationProperties("app.jwt")
public record JwtProperties(@NotBlank String secret, @NotNull Duration expiration) {

    static final int MIN_SECRET_BYTES = 32;
    static final Duration MAX_EXPIRATION = Duration.ofHours(24);

    public JwtProperties {
        if (secret != null && secret.startsWith("${")) {
            // Spring leaves an unresolvable placeholder as literal text instead of failing.
            throw new IllegalArgumentException("JWT_SECRET is not set; generate one with: openssl rand -base64 32");
        }
        if (secret != null && !secret.isBlank()) {
            byte[] key;
            try {
                key = Base64.getDecoder().decode(secret.strip());
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("app.jwt.secret (JWT_SECRET) must be base64-encoded");
            }
            if (key.length < MIN_SECRET_BYTES) {
                throw new IllegalArgumentException("app.jwt.secret (JWT_SECRET) must decode to at least "
                        + MIN_SECRET_BYTES + " bytes; generate one with: openssl rand -base64 32");
            }
        }
        if (expiration != null && (expiration.compareTo(Duration.ofMinutes(1)) < 0
                || expiration.compareTo(MAX_EXPIRATION) > 0)) {
            throw new IllegalArgumentException("app.jwt.expiration must be between 1 minute and 24 hours");
        }
    }

    /** Never print the secret, e.g. in a failure analysis or debug log. */
    @Override
    public String toString() {
        return "JwtProperties[secret=***, expiration=" + expiration + "]";
    }
}
