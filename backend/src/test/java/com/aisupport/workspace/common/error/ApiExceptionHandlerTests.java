package com.aisupport.workspace.common.error;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Every error path returns an RFC 9457 problem in the shape of API_DOCUMENTATION.md, with the right status,
 * and never leaks internal details. Security filters are off: authentication arrives in Phase 3.
 */
@WebMvcTest(ErrorTestController.class)
@AutoConfigureMockMvc(addFilters = false)
class ApiExceptionHandlerTests {

    private static final String BASE = "/test/errors";

    @Autowired
    private MockMvc mvc;

    @Test
    void notFoundIs404WithResourceInDetail() throws Exception {
        expectProblem(mvc.perform(get(BASE + "/not-found")), 404, "Resource not found", "Ticket 42 not found")
                .andExpect(jsonPath("$.instance").value(BASE + "/not-found"));
    }

    @Test
    void conflictIs409() throws Exception {
        expectProblem(mvc.perform(get(BASE + "/conflict")), 409, "Conflict",
                "A customer with this email already exists");
    }

    @Test
    void invalidStateTransitionIs409() throws Exception {
        expectProblem(mvc.perform(get(BASE + "/invalid-transition")), 409, "Invalid state transition",
                "Cannot change status from CLOSED to IN_PROGRESS");
    }

    @Test
    void forbiddenIs403WithOurMessage() throws Exception {
        expectProblem(mvc.perform(get(BASE + "/forbidden")), 403, "Forbidden",
                "Agents can only assign tickets to themselves");
    }

    @Test
    void springSecurityAccessDeniedIs403WithoutFrameworkMessage() throws Exception {
        expectProblem(mvc.perform(get(BASE + "/access-denied")), 403, "Forbidden",
                "You do not have permission to perform this action")
                .andExpect(content().string(not(containsString("hasRole"))));
    }

    @Test
    void optimisticLockIs409() throws Exception {
        expectProblem(mvc.perform(get(BASE + "/optimistic-lock")), 409, "Concurrent modification",
                "The resource was changed by someone else. Reload it and try again.");
    }

    @Test
    void dataIntegrityViolationIs409WithoutConstraintName() throws Exception {
        expectProblem(mvc.perform(get(BASE + "/data-integrity")), 409, "Conflict",
                "The request conflicts with existing data")
                .andExpect(content().string(not(containsString("uq_users_email"))));
    }

    @Test
    void unexpectedExceptionIs500WithoutInternals() throws Exception {
        expectProblem(mvc.perform(get(BASE + "/unexpected")), 500, "Internal server error",
                "An unexpected error occurred")
                .andExpect(content().string(not(containsString("hunter2"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void invalidBodyIs400WithSortedFieldErrors() throws Exception {
        String body = """
                { "subject": " ", "email": "not-an-email", "phone": "01234567890123" }
                """;
        expectValidationProblem(mvc.perform(post(BASE + "/validated")
                .contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(jsonPath("$.instance").value(BASE + "/validated"))
                .andExpect(jsonPath("$.errors.length()").value(3))
                .andExpect(jsonPath("$.errors[0].field").value("email"))
                .andExpect(jsonPath("$.errors[0].message").value("must be a well-formed email address"))
                .andExpect(jsonPath("$.errors[1].field").value("phone"))
                .andExpect(jsonPath("$.errors[2].field").value("subject"))
                .andExpect(jsonPath("$.errors[2].message").value("must not be blank"));
    }

    @Test
    void validBodyPasses() throws Exception {
        mvc.perform(post(BASE + "/validated").contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"subject\": \"Refund\", \"email\": \"a@b.com\" }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subject").value("Refund"));
    }

    @Test
    void invalidRequestParamIs400WithFieldError() throws Exception {
        expectValidationProblem(mvc.perform(get(BASE + "/param").param("limit", "0")))
                .andExpect(jsonPath("$.errors[0].field").value("limit"))
                .andExpect(jsonPath("$.errors[0].message").value("must be greater than or equal to 1"));
    }

    @Test
    void invalidRequestParameterExceptionIs400WithFieldError() throws Exception {
        expectValidationProblem(mvc.perform(get(BASE + "/bad-parameter")))
                .andExpect(jsonPath("$.errors[0].field").value("sort"))
                .andExpect(jsonPath("$.errors[0].message").value("Cannot sort by 'passwordHash'"));
    }

    @Test
    void malformedJsonIs400Problem() throws Exception {
        mvc.perform(post(BASE + "/validated").contentType(MediaType.APPLICATION_JSON).content("{ not json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(content().string(not(containsString("tools.jackson"))));
    }

    @Test
    void pathVariableTypeMismatchIs400Problem() throws Exception {
        mvc.perform(get(BASE + "/typed/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void wrongMethodIs405Problem() throws Exception {
        mvc.perform(post(BASE + "/not-found"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    private static ResultActions expectProblem(ResultActions result, int status, String title, String detail)
            throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                // RFC 9457 §3.1: an absent "type" means "about:blank"; Spring omits the default value.
                .andExpect(jsonPath("$.type").doesNotExist())
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.detail").value(detail));
    }

    private static ResultActions expectValidationProblem(ResultActions result) throws Exception {
        return expectProblem(result, 400, ApiExceptionHandler.VALIDATION_TITLE, ApiExceptionHandler.VALIDATION_DETAIL);
    }
}
