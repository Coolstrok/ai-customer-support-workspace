package com.aisupport.workspace.config;

import java.nio.charset.StandardCharsets;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Synthetic demo data ({@code app.demo.*}, from {@code DEMO_DATA_ENABLED} and {@code DEMO_AGENT_PASSWORD}):
 * two agents, ten customers and twenty tickets, created once at startup. On in the {@code local} profile,
 * off unless enabled in production. When enabled, the agents' password (12 characters to 72 bytes) is
 * required, so a demo deployment never ships a password that is in the source code.
 */
@ConfigurationProperties("app.demo")
public record DemoProperties(boolean enabled, String agentPassword) {

    public DemoProperties {
        agentPassword = agentPassword == null || agentPassword.isBlank() || agentPassword.startsWith("${")
                ? null : agentPassword;
        if (enabled && (agentPassword == null || agentPassword.length() < 12
                || agentPassword.getBytes(StandardCharsets.UTF_8).length > 72)) {
            throw new IllegalArgumentException(
                    "DEMO_DATA_ENABLED=true needs DEMO_AGENT_PASSWORD (12 characters to 72 bytes)");
        }
    }

    @Override
    public String toString() {
        return "DemoProperties[enabled=" + enabled + ", agentPassword=***]";
    }
}
