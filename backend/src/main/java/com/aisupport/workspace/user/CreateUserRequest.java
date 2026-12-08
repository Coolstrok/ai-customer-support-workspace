package com.aisupport.workspace.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** {@code POST /api/v1/users}. The password limit is 72 because BCrypt ignores anything beyond 72 bytes. */
public record CreateUserRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Size(max = 120) String fullName,
        @NotNull UserRole role,
        @NotBlank @Size(min = 12, max = 72) String password) {

    @Override
    public String toString() {
        return "CreateUserRequest[email=" + email + ", fullName=" + fullName + ", role=" + role + ", password=***]";
    }
}
