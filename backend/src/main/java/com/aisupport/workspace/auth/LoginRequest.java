package com.aisupport.workspace.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * {@code POST /api/v1/auth/login} body. Only presence and size are validated: an email-format error would
 * tell an attacker more than "invalid email or password" does.
 */
public record LoginRequest(
        @NotBlank @Size(max = 255) String email,
        @NotBlank @Size(max = 128) String password) {

    /** Never print the password, e.g. in a debug log of request arguments. */
    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", password=***]";
    }
}
