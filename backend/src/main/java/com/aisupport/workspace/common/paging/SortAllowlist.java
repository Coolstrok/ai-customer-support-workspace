package com.aisupport.workspace.common.paging;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.aisupport.workspace.common.error.InvalidRequestParameterException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Makes a client-supplied {@link Pageable} safe to pass to a repository.
 *
 * <ul>
 *   <li>Only listed fields can be sorted on. Anything else is a 400, instead of a 500 from an unknown
 *       property or a sort on a sensitive one such as {@code passwordHash}.</li>
 *   <li>API field names can map to entity paths, e.g. {@code assignee} → {@code assignedTo.fullName}.</li>
 *   <li>The page size is capped at {@value #MAX_PAGE_SIZE}.</li>
 *   <li>No sort → the list's default sort. {@code id} is always appended as a tiebreaker, so rows with
 *       equal sort values cannot move between pages.</li>
 * </ul>
 *
 * <p>Each list endpoint declares one instance as a constant and calls {@link #sanitize(Pageable)}.
 */
public final class SortAllowlist {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    private static final String TIEBREAKER = "id";

    private final Map<String, String> fields;
    private final Sort defaultSort;

    private SortAllowlist(Map<String, String> fields, Sort defaultSort) {
        if (fields.isEmpty()) {
            throw new IllegalArgumentException("At least one sortable field is required");
        }
        this.fields = Map.copyOf(fields);
        this.defaultSort = defaultSort;
    }

    /** API field names that are also the entity property names. */
    public static SortAllowlist of(Sort defaultSort, String... fields) {
        Map<String, String> identity = new LinkedHashMap<>();
        Arrays.stream(fields).forEach(field -> identity.put(field, field));
        return new SortAllowlist(identity, defaultSort);
    }

    /** API field name → entity property path. */
    public static SortAllowlist of(Sort defaultSort, Map<String, String> fields) {
        return new SortAllowlist(fields, defaultSort);
    }

    public Pageable sanitize(Pageable requested) {
        int page = requested.isPaged() ? Math.max(requested.getPageNumber(), 0) : 0;
        int size = requested.isPaged() ? Math.clamp(requested.getPageSize(), 1, MAX_PAGE_SIZE) : DEFAULT_PAGE_SIZE;
        return PageRequest.of(page, size, withTiebreaker(translate(requested.getSort())));
    }

    private Sort translate(Sort requested) {
        if (requested.isUnsorted()) {
            return defaultSort;
        }
        List<Sort.Order> orders = new ArrayList<>();
        for (Sort.Order order : requested) {
            String property = fields.get(order.getProperty());
            if (property == null) {
                throw new InvalidRequestParameterException("sort",
                        "Cannot sort by '" + order.getProperty() + "'. Allowed: " + String.join(", ", allowedNames()));
            }
            Sort.Order mapped = new Sort.Order(order.getDirection(), property);
            orders.add(order.isIgnoreCase() ? mapped.ignoreCase() : mapped);
        }
        return Sort.by(orders);
    }

    private static Sort withTiebreaker(Sort sort) {
        if (sort.getOrderFor(TIEBREAKER) != null) {
            return sort;
        }
        Sort.Direction direction = sort.stream().findFirst().map(Sort.Order::getDirection).orElse(Sort.Direction.ASC);
        return sort.and(Sort.by(direction, TIEBREAKER));
    }

    private List<String> allowedNames() {
        return fields.keySet().stream().sorted().toList();
    }
}
