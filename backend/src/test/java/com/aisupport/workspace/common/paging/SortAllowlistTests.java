package com.aisupport.workspace.common.paging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.data.domain.Sort.Direction.ASC;
import static org.springframework.data.domain.Sort.Direction.DESC;

import java.util.List;
import java.util.Map;

import com.aisupport.workspace.common.error.InvalidRequestParameterException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

class SortAllowlistTests {

    private final SortAllowlist tickets = SortAllowlist.of(Sort.by(DESC, "createdAt"),
            Map.of("createdAt", "createdAt", "priority", "priority", "assignee", "assignedTo.fullName"));

    @Test
    void noSortUsesDefaultPlusIdTiebreaker() {
        Pageable result = tickets.sanitize(PageRequest.of(2, 20));

        assertThat(result.getPageNumber()).isEqualTo(2);
        assertThat(result.getPageSize()).isEqualTo(20);
        assertThat(result.getSort()).containsExactly(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
    }

    @Test
    void allowedFieldsKeepDirectionAndAliasesAreTranslated() {
        Pageable result = tickets.sanitize(PageRequest.of(0, 10,
                Sort.by(Sort.Order.asc("priority"), Sort.Order.desc("assignee").ignoreCase())));

        assertThat(result.getSort()).containsExactly(
                Sort.Order.asc("priority"),
                Sort.Order.desc("assignedTo.fullName").ignoreCase(),
                Sort.Order.asc("id"));
    }

    @Test
    void explicitIdSortIsNotDuplicated() {
        SortAllowlist users = SortAllowlist.of(Sort.by(ASC, "id"), "id", "email");

        Pageable result = users.sanitize(PageRequest.of(0, 10, Sort.by(DESC, "id")));

        assertThat(result.getSort()).containsExactly(Sort.Order.desc("id"));
    }

    @Test
    void unknownSortFieldIsRejectedNamingAllowedFields() {
        assertThatThrownBy(() -> tickets.sanitize(PageRequest.of(0, 10, Sort.by("passwordHash"))))
                .isInstanceOf(InvalidRequestParameterException.class)
                .hasMessage("Cannot sort by 'passwordHash'. Allowed: assignee, createdAt, priority")
                .extracting("parameter").isEqualTo("sort");
    }

    @Test
    void entityPathBehindAnAliasCannotBeUsedDirectly() {
        assertThatThrownBy(() -> tickets.sanitize(PageRequest.of(0, 10, Sort.by("assignedTo.fullName"))))
                .isInstanceOf(InvalidRequestParameterException.class);
    }

    @Test
    void pageSizeIsCappedAtMaximum() {
        assertThat(tickets.sanitize(PageRequest.of(0, 500)).getPageSize()).isEqualTo(SortAllowlist.MAX_PAGE_SIZE);
        assertThat(tickets.sanitize(PageRequest.of(0, 100)).getPageSize()).isEqualTo(100);
    }

    @Test
    void unpagedRequestGetsFirstDefaultPage() {
        Pageable result = tickets.sanitize(Pageable.unpaged());

        assertThat(result.getPageNumber()).isZero();
        assertThat(result.getPageSize()).isEqualTo(SortAllowlist.DEFAULT_PAGE_SIZE);
        assertThat(result.getSort()).containsExactly(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
    }

    @Test
    void emptyAllowlistIsAProgrammingError() {
        assertThatThrownBy(() -> SortAllowlist.of(Sort.by("id"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pageResponseCopiesPageMetadataAndMapsContent() {
        var page = new PageImpl<>(List.of(1, 2, 3), PageRequest.of(1, 3), 10);

        PageResponse<String> response = PageResponse.from(page, n -> "#" + n);

        assertThat(response).isEqualTo(new PageResponse<>(List.of("#1", "#2", "#3"), 1, 3, 10, 4));
    }

    @Test
    void emptyPageResponse() {
        PageResponse<String> response = PageResponse.from(new PageImpl<String>(List.of(), PageRequest.of(0, 20), 0));

        assertThat(response.content()).isEmpty();
        assertThat(response.totalElements()).isZero();
        assertThat(response.totalPages()).isZero();
    }
}
