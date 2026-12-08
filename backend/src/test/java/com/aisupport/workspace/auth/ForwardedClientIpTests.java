package com.aisupport.workspace.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import com.aisupport.workspace.support.FakeAiConfiguration;
import com.aisupport.workspace.support.PostgresTestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Behind Render's proxy (task 3.5): with {@code server.forward-headers-strategy=native}, as in the prod profile,
 * Tomcat takes the client IP from {@code X-Forwarded-For}, and that IP is what the rate limiter counts and the
 * audit log stores. Needs a real server: MockMvc has no Tomcat valves. Uses its own context and database.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.forward-headers-strategy=native")
@Import({PostgresTestcontainersConfiguration.class, FakeAiConfiguration.class})
@ActiveProfiles("test")
class ForwardedClientIpTests {

    private final HttpClient http = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private int loginFrom(String forwardedFor, String email) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", forwardedFor)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"" + email + "\",\"password\":\"not-the-password\"}"))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void forwardedIpIsRateLimitedAndAudited() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertThat(loginFrom("203.0.113.50", "xff-" + i + "@test.local")).isEqualTo(401);
        }

        assertThat(loginFrom("203.0.113.50", "xff-new@test.local")).as("same forwarded IP").isEqualTo(429);
        assertThat(loginFrom("203.0.113.51", "xff-other@test.local")).as("different forwarded IP").isEqualTo(401);

        List<String> ips = jdbc.queryForList(
                "SELECT DISTINCT ip_address FROM audit_logs WHERE details->>'email' LIKE 'xff-%' ORDER BY 1", String.class);
        assertThat(ips).containsExactly("203.0.113.50", "203.0.113.51");
    }
}
