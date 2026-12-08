package com.aisupport.workspace.user;

import jakarta.validation.constraints.NotNull;

/** {@code PATCH /api/v1/users/{id}/status}. Deactivating revokes the user's tokens. */
public record UpdateUserStatusRequest(@NotNull Boolean active) {
}
