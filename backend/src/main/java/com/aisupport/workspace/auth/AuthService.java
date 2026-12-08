package com.aisupport.workspace.auth;

import java.util.Optional;
import java.util.UUID;

import com.aisupport.workspace.common.EmailAddresses;
import com.aisupport.workspace.common.error.InvalidCredentialsException;
import com.aisupport.workspace.common.error.ResourceNotFoundException;
import com.aisupport.workspace.security.JwtService;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRepository;
import com.aisupport.workspace.user.UserResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Email/password login (FR-AUTH-1, -2, -5, -7) and the current user's profile (FR-AUTH-6). */
@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    /**
     * Compared against when the email is unknown, so an unknown email costs the same BCrypt work as a wrong
     * password and response timing does not reveal which emails exist.
     */
    private final String unknownUserHash;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /** @throws InvalidCredentialsException for an unknown email, a wrong password or a deactivated account alike */
    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        Optional<User> found = users.findByEmail(EmailAddresses.normalize(request.email()));
        boolean passwordMatches = matches(request.password(), found.map(User::getPasswordHash).orElse(unknownUserHash));
        User user = found.filter(u -> passwordMatches && u.isActive()).orElseThrow(InvalidCredentialsException::new);
        JwtService.IssuedToken token = jwtService.issue(user);
        return new LoginResponse(token.value(), "Bearer", token.expiresIn(), UserResponse.from(user));
    }

    @Transactional(readOnly = true)
    public UserResponse currentUser(Long userId) {
        return users.findById(userId).map(UserResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));
    }

    /** BCrypt only uses the first 72 bytes and Spring rejects longer input; treat that as a non-match. */
    private boolean matches(String rawPassword, String hash) {
        try {
            return passwordEncoder.matches(rawPassword, hash);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
