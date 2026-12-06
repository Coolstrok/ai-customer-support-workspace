package com.aisupport.workspace.common.paging;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The real query-string path: Spring's {@code Pageable} resolver (configured in application.yml) →
 * {@link SortAllowlist} → {@link PageResponse} JSON, and a 400 problem for a bad sort.
 */
@WebMvcTest(PagingWebTests.PagingTestController.class)
@Import(PagingWebTests.PagingTestController.class) // nested test classes are excluded from scanning
@AutoConfigureMockMvc(addFilters = false)
class PagingWebTests {

    @RestController
    static class PagingTestController {

        private static final SortAllowlist SORTS = SortAllowlist.of(Sort.by(Sort.Direction.DESC, "createdAt"),
                "createdAt", "priority");

        /** Echoes the sanitized sort as the content, so the test can see what reached the "repository". */
        @GetMapping("/test/paging")
        PageResponse<String> list(Pageable pageable) {
            Pageable safe = SORTS.sanitize(pageable);
            List<String> orders = safe.getSort().stream().map(o -> o.getProperty() + ":" + o.getDirection()).toList();
            return PageResponse.from(new PageImpl<>(orders, safe, 134));
        }
    }

    @Autowired
    private MockMvc mvc;

    @Test
    void defaultsGiveDocumentedJsonShape() throws Exception {
        mvc.perform(get("/test/paging"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(134))
                .andExpect(jsonPath("$.totalPages").value(7))
                .andExpect(jsonPath("$.content[0]").value("createdAt:DESC"))
                .andExpect(jsonPath("$.content[1]").value("id:DESC"))
                .andExpect(jsonPath("$.pageable").doesNotExist());
    }

    @Test
    void sizeAbove100IsCapped() throws Exception {
        mvc.perform(get("/test/paging").param("size", "500").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.page").value(1));
    }

    @Test
    void allowedSortFromQueryString() throws Exception {
        mvc.perform(get("/test/paging").param("sort", "priority,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0]").value("priority:ASC"))
                .andExpect(jsonPath("$.content[1]").value("id:ASC"));
    }

    @Test
    void unknownSortFieldIs400Problem() throws Exception {
        mvc.perform(get("/test/paging").param("sort", "passwordHash,desc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors[0].field").value("sort"))
                .andExpect(jsonPath("$.errors[0].message")
                        .value("Cannot sort by 'passwordHash'. Allowed: createdAt, priority"));
    }
}
