package com.aisupport.workspace.config;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;

import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Browser origins allowed to call the API ({@code app.cors.*}, from the comma-separated
 * {@code CORS_ALLOWED_ORIGINS}). Used by {@code SecurityConfig} in Phase 3.
 *
 * <p>Each entry must be an exact origin, {@code scheme://host[:port]}. Browsers send the origin without a
 * path or trailing slash, so {@code https://app.vercel.app/} would never match; it is rejected at startup
 * instead of failing silently in production. Wildcards are rejected too.
 */
@Validated
@ConfigurationProperties("app.cors")
public record CorsProperties(@NotEmpty List<String> allowedOrigins) {

    public CorsProperties {
        if (allowedOrigins != null) {
            allowedOrigins = allowedOrigins.stream().map(String::strip).toList();
            allowedOrigins.forEach(CorsProperties::requireOrigin);
        }
    }

    private static void requireOrigin(String origin) {
        if (origin.startsWith("${")) {
            // Spring leaves an unresolvable placeholder as literal text instead of failing.
            throw new IllegalArgumentException("CORS_ALLOWED_ORIGINS is not set, e.g. https://<app>.vercel.app");
        }
        String problem = null;
        try {
            URI uri = new URI(origin);
            if (!"http".equals(uri.getScheme()) && !"https".equals(uri.getScheme())) {
                problem = "must start with http:// or https://";
            } else if (uri.getHost() == null || origin.contains("*")) {
                problem = "must name one host (no wildcards)";
            } else if (!uri.getRawPath().isEmpty() || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || uri.getRawUserInfo() != null) {
                problem = "must be only scheme://host[:port], without a path or trailing slash";
            }
        } catch (URISyntaxException ex) {
            problem = "is not a valid URL";
        }
        if (problem != null) {
            throw new IllegalArgumentException(
                    "app.cors.allowed-origins (CORS_ALLOWED_ORIGINS): '" + origin + "' " + problem);
        }
    }
}
