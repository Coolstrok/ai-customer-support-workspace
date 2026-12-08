package com.aisupport.workspace.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.TestUsers;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** Task 3.8: the admin user-management API through the real security chain and database. */
@Transactional
class UserManagementIntegrationTests extends AbstractIntegrationTest {

    private static final String USERS = "/api/v1/users";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private JdbcTemplate jdbc;

    private User admin;
    private String adminBearer;

    @BeforeEach
    void signInAsAdmin() {
        admin = testUsers.admin();
        adminBearer = testUsers.bearer(admin);
    }

    private ResultActions asAdmin(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, adminBearer));
    }

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, testUsers.bearer(user)));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String auditDetails(String action, Long entityId) {
        return jdbc.queryForObject("SELECT details::text FROM audit_logs WHERE action = ? AND entity_id = ?",
                String.class, action, entityId);
    }

    // ---- access rules ----

    @Test
    void agentsGet403OnEveryAdminEndpoint() throws Exception {
        User agent = testUsers.agent();
        User other = testUsers.agent();

        as(agent, get(USERS)).andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("You do not have permission to perform this action"));
        as(agent, get(USERS + "/" + other.getId())).andExpect(status().isForbidden());
        as(agent, json(post(USERS), """
                {"email":"x@test.local","fullName":"X","role":"ADMIN","password":"long-enough-password"}"""))
                .andExpect(status().isForbidden());
        as(agent, json(patch(USERS + "/" + agent.getId()), "{\"role\":\"ADMIN\"}")).andExpect(status().isForbidden());
        as(agent, json(patch(USERS + "/" + other.getId() + "/status"), "{\"active\":false}"))
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE id = ?", String.class, agent.getId()))
                .isEqualTo("SUPPORT_AGENT");
    }

    @Test
    void anonymousCallsAre401() throws Exception {
        mvc.perform(get(USERS)).andExpect(status().isUnauthorized());
        mvc.perform(get(USERS + "/agents")).andExpect(status().isUnauthorized());
    }

    // ---- list and get ----

    @Test
    void listIsPagedFilteredAndNeverShowsHashes() throws Exception {
        User agent = testUsers.agent();
        User inactive = testUsers.agent();
        inactive.deactivate();
        testUsers.save(inactive);

        asAdmin(get(USERS).param("role", "SUPPORT_AGENT").param("active", "true").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.content[*].id", hasItem(agent.getId().intValue())))
                .andExpect(jsonPath("$.content[*].id", not(hasItem(inactive.getId().intValue()))))
                .andExpect(jsonPath("$.content[*].id", not(hasItem(admin.getId().intValue()))))
                .andExpect(jsonPath("$.content[*].role", everyItem(is("SUPPORT_AGENT"))))
                .andExpect(content().string(not(containsString("password"))));

        asAdmin(get(USERS).param("active", "false").param("size", "100"))
                .andExpect(jsonPath("$.content[*].id", hasItem(inactive.getId().intValue())))
                .andExpect(jsonPath("$.content[*].active", everyItem(is(false))));
    }

    @Test
    void listRejectsUnknownSortFields() throws Exception {
        asAdmin(get(USERS).param("sort", "passwordHash,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("sort"));
    }

    @Test
    void listSortsByAnAllowedField() throws Exception {
        testUsers.agent();

        asAdmin(get(USERS).param("sort", "email,asc")).andExpect(status().isOk());
    }

    @Test
    void getUnknownUserIs404() throws Exception {
        asAdmin(get(USERS + "/999999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("User 999999999 not found"));
    }

    // ---- create ----

    @Test
    void createReturns201AndTheUserCanSignIn() throws Exception {
        String body = asAdmin(json(post(USERS), """
                {"email":"New.Agent@Test.Local","fullName":" New Agent ","role":"SUPPORT_AGENT",
                 "password":"a-strong-password"}"""))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString(USERS + "/")))
                .andExpect(jsonPath("$.email").value("new.agent@test.local"))
                .andExpect(jsonPath("$.fullName").value("New Agent"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(content().string(not(containsString("password"))))
                .andReturn().getResponse().getContentAsString();
        Long id = ((Number) JsonPath.read(body, "$.id")).longValue();

        mvc.perform(json(post("/api/v1/auth/login"), """
                        {"email":"new.agent@test.local","password":"a-strong-password"}"""))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT actor_user_id FROM audit_logs WHERE action = 'USER_CREATED' "
                + "AND entity_id = ?", Long.class, id)).isEqualTo(admin.getId());
        assertThat(auditDetails("USER_CREATED", id)).contains("new.agent@test.local").doesNotContain("a-strong-password");
    }

    @Test
    void duplicateEmailIs409CaseInsensitively() throws Exception {
        User existing = testUsers.agent();

        asAdmin(json(post(USERS), """
                {"email":"%s","fullName":"Dup","role":"SUPPORT_AGENT","password":"a-strong-password"}"""
                .formatted(existing.getEmail().toUpperCase())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("A user with this email already exists"));
    }

    @Test
    void invalidCreateIs400WithFieldErrors() throws Exception {
        asAdmin(json(post(USERS), """
                {"email":"not-an-email","fullName":"","password":"short"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("email")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("fullName")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("password")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("role")));
    }

    // ---- update ----

    @Test
    void roleChangeRevokesTheUsersTokensAndIsAudited() throws Exception {
        User agent = testUsers.agent();
        String agentBearer = testUsers.bearer(agent);

        asAdmin(json(patch(USERS + "/" + agent.getId()), "{\"fullName\":\"Renamed Agent\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Renamed Agent"))
                .andExpect(jsonPath("$.role").value("ADMIN"));

        mvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, agentBearer))
                .andExpect(status().isUnauthorized());
        assertThat(auditDetails("USER_UPDATED", agent.getId()))
                .contains("\"from\": \"SUPPORT_AGENT\"", "\"to\": \"ADMIN\"", "Renamed Agent");
    }

    @Test
    void renameKeepsTokensValid() throws Exception {
        User agent = testUsers.agent();
        String agentBearer = testUsers.bearer(agent);

        asAdmin(json(patch(USERS + "/" + agent.getId()), "{\"fullName\":\"Only A Rename\"}")).andExpect(status().isOk());

        mvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, agentBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Only A Rename"));
    }

    @Test
    void adminCannotChangeOwnRole() throws Exception {
        asAdmin(json(patch(USERS + "/" + admin.getId()), "{\"role\":\"SUPPORT_AGENT\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Admins cannot change their own role"));
    }

    @Test
    void emptyOrBlankUpdateIs400() throws Exception {
        User agent = testUsers.agent();

        asAdmin(json(patch(USERS + "/" + agent.getId()), "{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("Provide fullName and/or role"));
        asAdmin(json(patch(USERS + "/" + agent.getId()), "{\"fullName\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("fullName"));
    }

    // ---- status ----

    @Test
    void deactivationBlocksLoginAndTokensUntilReactivated() throws Exception {
        User agent = testUsers.agent();
        String agentBearer = testUsers.bearer(agent);
        String statusPath = USERS + "/" + agent.getId() + "/status";
        String login = "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(agent.getEmail(), TestUsers.PASSWORD);

        asAdmin(json(patch(statusPath), "{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        mvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, agentBearer))
                .andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/v1/auth/login"), login)).andExpect(status().isUnauthorized());

        asAdmin(json(patch(statusPath), "{\"active\":true}")).andExpect(jsonPath("$.active").value(true));
        mvc.perform(json(post("/api/v1/auth/login"), login)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, agentBearer))
                .andExpect(status().isUnauthorized()); // the old token stays revoked

        assertThat(jdbc.queryForList("SELECT action FROM audit_logs WHERE entity_id = ? AND action LIKE 'USER_%' "
                + "ORDER BY id", String.class, agent.getId())).containsExactly("USER_DEACTIVATED", "USER_ACTIVATED");
    }

    @Test
    void adminCannotDeactivateThemselves() throws Exception {
        asAdmin(json(patch(USERS + "/" + admin.getId() + "/status"), "{\"active\":false}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Admins cannot deactivate their own account"));
        assertThat(jdbc.queryForObject("SELECT active FROM users WHERE id = ?", Boolean.class, admin.getId())).isTrue();
    }

    @Test
    void statusRequiresTheActiveField() throws Exception {
        User agent = testUsers.agent();

        asAdmin(json(patch(USERS + "/" + agent.getId() + "/status"), "{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("active"));
    }

    // ---- agents dropdown ----

    @Test
    void agentListShowsOnlyActiveAgentsAndIsOpenToAgents() throws Exception {
        User agent = testUsers.agent();
        User inactive = testUsers.agent();
        inactive.deactivate();
        testUsers.save(inactive);

        as(agent, get(USERS + "/agents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(agent.getId().intValue())))
                .andExpect(jsonPath("$[*].id", not(hasItem(inactive.getId().intValue()))))
                .andExpect(jsonPath("$[*].id", not(hasItem(admin.getId().intValue()))))
                .andExpect(jsonPath("$[0].email").doesNotExist());
    }
}
