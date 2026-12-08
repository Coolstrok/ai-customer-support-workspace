package com.aisupport.workspace.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import com.aisupport.workspace.config.JwtProperties;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.util.ReflectionTestUtils;

class JwtServiceTests {

    private static final String SECRET = "dGVzdC1wcm9maWxlLW9ubHktand0LXNlY3JldC1ub3QtZm9yLXByb2R1Y3Rpb24=";
    private static final String OTHER_SECRET = Base64.getEncoder()
            .encodeToString("a-completely-different-secret-of-enough-length".getBytes(StandardCharsets.UTF_8));
    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");

    private static JwtService service(String secret, Instant now) {
        return new JwtService(new JwtProperties(secret, Duration.ofMinutes(60)), Clock.fixed(now, ZoneOffset.UTC));
    }

    private static User user() {
        User user = new User("Agent@Demo.Local", "$2a$10$hash", "Alex Agent", UserRole.SUPPORT_AGENT);
        ReflectionTestUtils.setField(user, "id", 7L);
        user.changeRole(UserRole.ADMIN); // tokenVersion 1
        return user;
    }

    @Test
    void issuedTokenCarriesTheDocumentedClaims() {
        JwtService jwt = service(SECRET, NOW);

        JwtService.IssuedToken token = jwt.issue(user());
        Jwt decoded = jwt.decode(token.value());

        assertThat(token.expiresIn()).isEqualTo(3600);
        assertThat(decoded.getSubject()).isEqualTo("7");
        assertThat(decoded.getClaimAsString("iss")).isEqualTo(JwtService.ISSUER);
        assertThat(decoded.getClaimAsString("email")).isEqualTo("agent@demo.local");
        assertThat(decoded.getClaimAsString("role")).isEqualTo("ADMIN");
        assertThat(((Number) decoded.getClaim("tv")).intValue()).isEqualTo(1);
        assertThat(decoded.getIssuedAt()).isEqualTo(NOW);
        assertThat(decoded.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(60)));
        assertThat(decoded.getHeaders()).containsEntry("alg", "HS256");
    }

    @Test
    void tokenIsValidJustBeforeExpiryWithinClockSkew() {
        String token = service(SECRET, NOW).issue(user()).value();

        assertThat(service(SECRET, NOW.plus(Duration.ofMinutes(60)).plusSeconds(29)).decode(token)).isNotNull();
    }

    @Test
    void expiredTokenIsRejected() {
        String token = service(SECRET, NOW).issue(user()).value();
        JwtService later = service(SECRET, NOW.plus(Duration.ofMinutes(60)).plus(JwtService.CLOCK_SKEW).plusSeconds(1));

        assertThatThrownBy(() -> later.decode(token))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void tamperedPayloadIsRejected() {
        String[] parts = service(SECRET, NOW).issue(user()).value().split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                .replace("\"role\":\"ADMIN\"", "\"role\":\"SUPPORT_AGENT\"");
        assertThat(payload).contains("SUPPORT_AGENT"); // the forgery really changed something
        String forged = parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + "." + parts[2];

        assertThatThrownBy(() -> service(SECRET, NOW).decode(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() {
        String foreign = service(OTHER_SECRET, NOW).issue(user()).value();

        assertThatThrownBy(() -> service(SECRET, NOW).decode(foreign)).isInstanceOf(JwtException.class);
    }

    @Test
    void unsignedAlgNoneTokenIsRejected() {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        String payload = service(SECRET, NOW).issue(user()).value().split("\\.")[1];

        assertThatThrownBy(() -> service(SECRET, NOW).decode(header + "." + payload + "."))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void garbageIsRejected() {
        assertThatThrownBy(() -> service(SECRET, NOW).decode("not-a-jwt")).isInstanceOf(JwtException.class);
    }
}
