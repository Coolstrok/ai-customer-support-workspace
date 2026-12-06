package com.aisupport.workspace.common.paging;

import java.util.List;
import java.util.function.Function;

import org.springframework.data.domain.Page;

/**
 * The JSON shape of every paginated list (API_DOCUMENTATION.md, "Pagination"):
 * {@code { "content": [...], "page": 0, "size": 20, "totalElements": 134, "totalPages": 7 }}.
 *
 * <p>Controllers return this record instead of Spring's {@link Page}, whose JSON form is not a stable API.
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public PageResponse {
        content = List.copyOf(content);
    }

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    /** Converts entities to DTOs on the way out, so entities never reach the JSON layer. */
    public static <E, T> PageResponse<T> from(Page<E> page, Function<? super E, ? extends T> mapper) {
        return from(page.map(mapper));
    }
}
