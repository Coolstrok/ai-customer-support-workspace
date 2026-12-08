package com.aisupport.workspace.security;

import java.security.Principal;
import java.util.List;

import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRole;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * The signed-in user, as the security context holds it for one request. Built from the database row (not
 * only from the token), so it always reflects the user's current role. Controllers receive it with
 * {@code @AuthenticationPrincipal AuthenticatedUser user}.
 */
public record AuthenticatedUser(Long id, String email, String fullName, UserRole role) implements Principal {

    public static AuthenticatedUser from(User user) {
        return new AuthenticatedUser(user.getId(), user.getEmail(), user.getFullName(), user.getRole());
    }

    public boolean isAdmin() {
        return role == UserRole.ADMIN;
    }

    /** {@code ROLE_ADMIN} or {@code ROLE_SUPPORT_AGENT}, as {@code hasRole('ADMIN')} expects. */
    public List<GrantedAuthority> authorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getName() {
        return email;
    }
}
