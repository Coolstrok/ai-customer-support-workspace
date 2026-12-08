package com.aisupport.workspace.user;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** {@code PATCH /api/v1/users/{id}}: send at least one field. A role change revokes the user's tokens. */
public record UpdateUserRequest(
        @Size(max = 120) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String fullName,
        UserRole role) {
}
