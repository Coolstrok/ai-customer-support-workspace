package com.aisupport.workspace.support;

import java.util.UUID;

import com.aisupport.workspace.security.JwtService;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRepository;
import com.aisupport.workspace.user.UserRole;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Creates users with unique emails and issues real tokens for them. */
@TestComponent
public class TestUsers {

    public static final String PASSWORD = "correct-horse-battery-staple";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    TestUsers(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public User create(UserRole role) {
        String email = role.name().toLowerCase() + "-" + UUID.randomUUID() + "@test.local";
        return users.saveAndFlush(new User(email, passwordEncoder.encode(PASSWORD), "Test " + role, role));
    }

    public User admin() {
        return create(UserRole.ADMIN);
    }

    public User agent() {
        return create(UserRole.SUPPORT_AGENT);
    }

    public String bearer(User user) {
        return "Bearer " + jwtService.issue(user).value();
    }

    public User save(User user) {
        return users.saveAndFlush(user);
    }
}
