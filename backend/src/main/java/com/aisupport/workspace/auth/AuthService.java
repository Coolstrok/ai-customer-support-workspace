package com.aisupport.workspace.auth;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.aisupport.workspace.audit.ActorType;
import com.aisupport.workspace.audit.AuditAction;
import com.aisupport.workspace.audit.AuditService;
import com.aisupport.workspace.common.EmailAddresses;
import com.aisupport.workspace.common.error.InvalidCredentialsException;
import com.aisupport.workspace.common.error.ResourceNotFoundException;
import com.aisupport.workspace.common.error.TooManyRequestsException;
import com.aisupport.workspace.security.JwtService;
import com.aisupport.workspace.security.LoginRateLimiter;
import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRepository;
import com.aisupport.workspace.user.UserResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Email/password login (FR-AUTH-1, -2, -5, -7) and the current user's profile (FR-AUTH-6).
 *
 * <p>Every attempt is audited (FR-AUD-1) and failures feed the rate limiter (NFR-SEC-6). The audit entry keeps
 * the real reason for admins; the caller only ever sees the generic message.
 */
@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginRateLimiter rateLimiter;
    private final AuditService auditService;

    /**
     * Compared against when the email is unknown, so an unknown email costs the same BCrypt work as a wrong
     * password and response timing does not reveal which emails exist.
     */
    private final String unknownUserHash;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService,
                       LoginRateLimiter rateLimiter, AuditService auditService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.rateLimiter = rateLimiter;
        this.auditService = auditService;
        this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /**
     * Deliberately not one transaction: each audit entry commits on its own, so failed attempts stay recorded
     * even though the request fails.
     *
     * @param ip the client IP, the rate limiter's per-IP key
     * @throws TooManyRequestsException    if the IP or the email is rate-limited (the password is not checked)
     * @throws InvalidCredentialsException for an unknown email, a wrong password or a deactivated account alike
     */
    public LoginResponse login(LoginRequest request, String ip) {
        String email = EmailAddresses.normalize(request.email());
        try {
            rateLimiter.checkAllowed(ip, email);
        } catch (TooManyRequestsException ex) {
            auditFailure(null, email, "RATE_LIMITED");
            throw ex;
        }

        Optional<User> found = users.findByEmail(email);
        boolean passwordMatches = matches(request.password(), found.map(User::getPasswordHash).orElse(unknownUserHash));
        if (found.isEmpty() || !passwordMatches || !found.get().isActive()) {
            rateLimiter.recordFailure(ip, email);
            String reason = found.isEmpty() ? "UNKNOWN_EMAIL" : !passwordMatches ? "BAD_PASSWORD" : "INACTIVE";
            auditFailure(found.map(User::getId).orElse(null), email, reason);
            throw new InvalidCredentialsException();
        }

        User user = found.get();
        rateLimiter.recordSuccess(email);
        auditService.recordAs(ActorType.USER, user.getId(), AuditAction.LOGIN_SUCCEEDED, "USER", user.getId(), null);
        JwtService.IssuedToken token = jwtService.issue(user);
        return new LoginResponse(token.value(), "Bearer", token.expiresIn(), UserResponse.from(user));
    }

    private void auditFailure(Long userId, String email, String reason) {
        auditService.recordAs(ActorType.USER, userId, AuditAction.LOGIN_FAILED, "USER", userId,
                Map.of("email", email, "reason", reason));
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
