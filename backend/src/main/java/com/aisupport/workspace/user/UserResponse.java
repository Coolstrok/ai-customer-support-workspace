package com.aisupport.workspace.user;

import java.time.Instant;

/** A user as the API shows it. Never contains the password hash (NFR-SEC-5). */
public record UserResponse(Long id, String email, String fullName, UserRole role, boolean active, Instant createdAt) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.getRole(), user.isActive(),
                user.getCreatedAt());
    }
}
