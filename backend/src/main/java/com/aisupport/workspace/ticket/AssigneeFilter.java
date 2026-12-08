package com.aisupport.workspace.ticket;

import com.aisupport.workspace.common.error.InvalidRequestParameterException;
import com.aisupport.workspace.security.AuthenticatedUser;

/** The {@code assignee} list filter: {@code me}, {@code unassigned} or a user ID. */
sealed interface AssigneeFilter {

    record Unassigned() implements AssigneeFilter {
    }

    record User(Long id) implements AssigneeFilter {
    }

    /** @return {@code null} for no filter */
    static AssigneeFilter parse(String value, AuthenticatedUser caller) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return switch (value.strip()) {
            case "me" -> new User(caller.id());
            case "unassigned" -> new Unassigned();
            default -> {
                try {
                    yield new User(Long.valueOf(value.strip()));
                } catch (NumberFormatException ex) {
                    throw new InvalidRequestParameterException("assignee", "must be 'me', 'unassigned' or a user ID");
                }
            }
        };
    }
}
