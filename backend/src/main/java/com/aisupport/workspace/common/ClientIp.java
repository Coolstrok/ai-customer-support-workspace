package com.aisupport.workspace.common;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The caller's IP for the current request, or {@code null} outside a request (startup, async work).
 *
 * <p>In the {@code prod} profile {@code server.forward-headers-strategy=native} makes Tomcat replace the
 * proxy's address with the client's from {@code X-Forwarded-For} before this is read. That header can be
 * forged by a client, so this IP is informational and only a best-effort rate-limit key (ARCHITECTURE §6).
 */
public final class ClientIp {

    private ClientIp() {
    }

    public static String current() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? of(attributes.getRequest())
                : null;
    }

    public static String of(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}
