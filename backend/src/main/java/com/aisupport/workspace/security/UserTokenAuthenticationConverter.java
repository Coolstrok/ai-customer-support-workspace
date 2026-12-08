package com.aisupport.workspace.security;

import com.aisupport.workspace.user.User;
import com.aisupport.workspace.user.UserRepository;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/**
 * Turns a token that passed signature and expiry checks into the request's authentication, after one
 * primary-key lookup that enforces revocation (FR-AUTH-5): the user must still exist, be active, and have the
 * same {@code token_version} as the token's {@code tv} claim. Deactivation and role changes bump that
 * version, so older tokens stop working immediately, without a blocklist.
 *
 * <p>Registered as a bean in {@link SecurityConfig}, not as a {@code @Component}: web test slices pick up
 * every {@code Converter} component, and this one needs the database.
 */
class UserTokenAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final String REVOKED = "The access token is no longer valid";

    private final UserRepository users;

    UserTokenAuthenticationConverter(UserRepository users) {
        this.users = users;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        Long userId = parseUserId(jwt.getSubject());
        Object tokenVersion = jwt.getClaims().get("tv");
        User user = users.findById(userId)
                .filter(User::isActive)
                .filter(u -> tokenVersion instanceof Number tv && tv.longValue() == u.getTokenVersion())
                .orElseThrow(() -> new InvalidBearerTokenException(REVOKED));
        AuthenticatedUser principal = AuthenticatedUser.from(user);
        return UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.authorities());
    }

    private static Long parseUserId(String subject) {
        try {
            return Long.valueOf(subject);
        } catch (NumberFormatException ex) {
            throw new InvalidBearerTokenException(REVOKED);
        }
    }
}
