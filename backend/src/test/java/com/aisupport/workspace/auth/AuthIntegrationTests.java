package com.aisupport.workspace.auth;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.TestUsers;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRole;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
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

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post(LOGIN).contentType(MediaType.APPLICATION_JSON)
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
        org.assertj.core.api.Assertions.assertThat(unknownEmail).isEqualTo(wrongPassword).isEqualTo(inactive);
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
