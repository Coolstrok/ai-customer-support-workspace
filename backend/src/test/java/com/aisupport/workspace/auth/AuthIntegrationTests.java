package com.aisupport.workspace.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.concurrent.atomic.AtomicInteger;

import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.TestUsers;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/** Login, /me, token revocation and the security rules, through the real filter chain and database. */
@Transactional
class AuthIntegrationTests extends AbstractIntegrationTest {

    private static final String LOGIN = "/api/v1/auth/login";
    private static final String ME = "/api/v1/auth/me";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestUsers testUsers;

    /** A fresh client IP per test (JUnit creates one instance per test), so rate-limit counts never leak across tests. */
    private static final AtomicInteger NEXT_IP = new AtomicInteger();
    private final String clientIp = "198.51.100." + (NEXT_IP.incrementAndGet() % 250 + 1);

    @Autowired
    private JdbcTemplate jdbc;

    private ResultActions login(String email, String password) throws Exception {
        return loginFrom(clientIp, email, password);
    }

    private ResultActions loginFrom(String ip, String email, String password) throws Exception {
        return mvc.perform(post(LOGIN).contentType(MediaType.APPLICATION_JSON)
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private static ResultActions expectGenericLoginFailure(ResultActions result) throws Exception {
        return result.andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Invalid email or password"));
    }

    // ---- login ----

    @Test
    void loginReturnsTokenAndUserWithoutPasswordHash() throws Exception {
        User agent = testUsers.agent();

        login(agent.getEmail(), TestUsers.PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.user.id").value(agent.getId()))
                .andExpect(jsonPath("$.user.email").value(agent.getEmail()))
                .andExpect(jsonPath("$.user.role").value("SUPPORT_AGENT"))
                .andExpect(jsonPath("$.user.active").value(true))
                .andExpect(content().string(not(containsString("password"))))
                .andExpect(content().string(not(containsString("$2a$"))));
    }

    @Test
    void loginTokenWorksForMe() throws Exception {
        User agent = testUsers.agent();
        String body = login(agent.getEmail(), TestUsers.PASSWORD).andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.accessToken");

        mvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(agent.getId()))
                .andExpect(jsonPath("$.fullName").value("Test SUPPORT_AGENT"))
                .andExpect(jsonPath("$.createdAt").isString());
    }

    @Test
    void loginEmailIsCaseAndWhitespaceInsensitive() throws Exception {
        User agent = testUsers.agent();

        login("  " + agent.getEmail().toUpperCase() + " ", TestUsers.PASSWORD).andExpect(status().isOk());
    }

    @Test
    void wrongPasswordUnknownEmailAndDeactivatedUserGetTheSameResponse() throws Exception {
        User agent = testUsers.agent();
        User deactivated = testUsers.agent();
        deactivated.deactivate();
        testUsers.save(deactivated);

        String wrongPassword = expectGenericLoginFailure(login(agent.getEmail(), "wrong-password"))
                .andReturn().getResponse().getContentAsString();
        String unknownEmail = expectGenericLoginFailure(login("nobody@test.local", TestUsers.PASSWORD))
                .andReturn().getResponse().getContentAsString();
        String inactive = expectGenericLoginFailure(login(deactivated.getEmail(), TestUsers.PASSWORD))
                .andReturn().getResponse().getContentAsString();

        // FR-AUTH-7: byte-for-byte identical, so the response does not reveal which emails exist.
        assertThat(unknownEmail).isEqualTo(wrongPassword).isEqualTo(inactive);
    }

    @Test
    void passwordLongerThanBcryptLimitIsAPlainFailure() throws Exception {
        User agent = testUsers.agent();

        expectGenericLoginFailure(login(agent.getEmail(), "x".repeat(100)));
    }

    @Test
    void blankLoginFieldsAre400() throws Exception {
        login("", "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("email"))
                .andExpect(jsonPath("$.errors[1].field").value("password"));
    }

    // ---- audit (task 3.6) ----

    @Test
    void successfulLoginIsAudited() throws Exception {
        User agent = testUsers.agent();

        login(agent.getEmail(), TestUsers.PASSWORD).andExpect(status().isOk());

        var row = jdbc.queryForMap("SELECT * FROM audit_logs WHERE action = 'LOGIN_SUCCEEDED' AND entity_id = ?",
                agent.getId());
        assertThat(row)
                .containsEntry("actor_type", "USER")
                .containsEntry("actor_user_id", agent.getId())
                .containsEntry("entity_type", "USER")
                .containsEntry("ip_address", clientIp);
    }

    @Test
    void failedLoginsAreAuditedWithTheRealReasonButNoPassword() throws Exception {
        User agent = testUsers.agent();
        User deactivated = testUsers.agent();
        deactivated.deactivate();
        testUsers.save(deactivated);
        String unknown = "ghost-" + clientIp + "@test.local";

        login(agent.getEmail(), "wrong-password-123");
        login(unknown, "whatever-password");
        login(deactivated.getEmail(), TestUsers.PASSWORD);

        assertThat(failureReasons(agent.getEmail())).containsExactly("BAD_PASSWORD");
        assertThat(failureReasons(unknown)).containsExactly("UNKNOWN_EMAIL");
        assertThat(failureReasons(deactivated.getEmail())).containsExactly("INACTIVE");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE details::text LIKE '%wrong-password-123%' "
                        + "OR details::text LIKE '%whatever-password%' OR details::text LIKE '%" + TestUsers.PASSWORD + "%'",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT actor_user_id FROM audit_logs WHERE action = 'LOGIN_FAILED' AND details->>'email' = ?",
                Long.class, unknown)).isNull();
    }

    private List<String> failureReasons(String email) {
        return jdbc.queryForList(
                "SELECT details->>'reason' FROM audit_logs WHERE action = 'LOGIN_FAILED' AND details->>'email' = ?",
                String.class, email);
    }

    // ---- rate limiting (task 3.5) ----

    @Test
    void fiveFailuresBlockTheEmailEvenWithTheRightPassword() throws Exception {
        User agent = testUsers.agent();
        for (int i = 0; i < 5; i++) {
            expectGenericLoginFailure(loginFrom("192.0.2." + (i + 1), agent.getEmail(), "wrong-password"));
        }

        login(agent.getEmail(), TestUsers.PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Too many requests"))
                .andExpect(jsonPath("$.detail").value("Too many failed login attempts. Try again later."));
        assertThat(failureReasons(agent.getEmail())).contains("RATE_LIMITED");
    }

    @Test
    void successResetsTheEmailCounter() throws Exception {
        User agent = testUsers.agent();
        for (int i = 0; i < 4; i++) {
            loginFrom("192.0.2." + (100 + i), agent.getEmail(), "wrong-password");
        }
        login(agent.getEmail(), TestUsers.PASSWORD).andExpect(status().isOk());

        loginFrom("192.0.2.150", agent.getEmail(), "wrong-password");
        login(agent.getEmail(), TestUsers.PASSWORD).andExpect(status().isOk());
    }

    // ---- tokens on protected endpoints ----

    @Test
    void missingTokenIs401Problem() throws Exception {
        mvc.perform(get(ME))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Authentication is required"))
                .andExpect(jsonPath("$.instance").value(ME));
    }

    @Test
    void malformedTokenIs401InvalidToken() throws Exception {
        mvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("invalid_token")))
                .andExpect(jsonPath("$.detail").value("The access token is invalid, expired or revoked"));
    }

    @Test
    void tokenIsRejectedAfterDeactivation() throws Exception {
        User agent = testUsers.agent();
        String bearer = testUsers.bearer(agent);
        mvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isOk());

        agent.deactivate();
        testUsers.save(agent);

        mvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("The access token is invalid, expired or revoked"));
    }

    @Test
    void tokenIsRejectedAfterRoleChangeAndNewTokenWorks() throws Exception {
        User agent = testUsers.agent();
        String oldBearer = testUsers.bearer(agent);

        agent.changeRole(UserRole.ADMIN);
        testUsers.save(agent);

        mvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, oldBearer)).andExpect(status().isUnauthorized());
        mvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, testUsers.bearer(agent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test
    void unknownApiPathNeedsAuthenticationFirst() throws Exception {
        mvc.perform(get("/api/v1/does-not-exist")).andExpect(status().isUnauthorized());
    }

    @Test
    void pathsOutsideTheApiAreDeniedEvenWhenSignedIn() throws Exception {
        User admin = testUsers.admin();

        mvc.perform(get("/actuator/env").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(admin)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    // ---- health (task 2.10) ----

    @Test
    void healthIsPublicWithoutDetails() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
    }

    @Test
    void healthDetailsAreShownToAdminsOnly() throws Exception {
        mvc.perform(get("/actuator/health").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(testUsers.admin())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.db.status").value("UP"));
        mvc.perform(get("/actuator/health").header(HttpHeaders.AUTHORIZATION, testUsers.bearer(testUsers.agent())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    // ---- CORS (NFR-SEC-2) ----

    @Test
    void corsPreflightFromAllowedOriginSucceeds() throws Exception {
        mvc.perform(options(LOGIN)
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"));
    }

    @Test
    void corsPreflightFromOtherOriginIsRejected() throws Exception {
        mvc.perform(options(LOGIN)
                        .header(HttpHeaders.ORIGIN, "https://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }
}
