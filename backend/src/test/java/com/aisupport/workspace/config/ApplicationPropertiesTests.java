package com.aisupport.workspace.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Binding and startup validation of the typed {@code app.*} settings. Each case starts a minimal context
 * with only {@link ApplicationPropertiesConfig}, the way the real app binds them at startup.
 */
class ApplicationPropertiesTests {

    /** 48 bytes when decoded. */
    private static final String STRONG_SECRET = "dGVzdC1wcm9maWxlLW9ubHktand0LXNlY3JldC1ub3QtZm9yLXByb2R1Y3Rpb24=";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ApplicationPropertiesConfig.class);

    private ApplicationContextRunner withValid(String... overrides) {
        return runner
                .withPropertyValues("app.jwt.secret=" + STRONG_SECRET, "app.jwt.expiration=60m",
                        "app.cors.allowed-origins=http://localhost:5173")
                .withPropertyValues(overrides);
    }

    @Test
    void validSettingsBind() {
        withValid("app.cors.allowed-origins=https://support-demo.vercel.app, http://localhost:5173")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(JwtProperties.class).expiration()).isEqualTo(Duration.ofMinutes(60));
                    assertThat(context.getBean(CorsProperties.class).allowedOrigins())
                            .isEqualTo(List.of("https://support-demo.vercel.app", "http://localhost:5173"));
                });
    }

    @Test
    void secretIsNeverPrinted() {
        withValid().run(context ->
                assertThat(context.getBean(JwtProperties.class).toString()).doesNotContain(STRONG_SECRET));
    }

    @Test
    void missingSecretStopsStartup() {
        runner.withPropertyValues("app.jwt.expiration=60m", "app.cors.allowed-origins=http://localhost:5173")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("secret"));
    }

    @Test
    void unsetEnvironmentVariablesAreNamedInTheError() {
        withValid("app.jwt.secret=${JWT_SECRET}")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("JWT_SECRET is not set"));
        withValid("app.cors.allowed-origins=${CORS_ALLOWED_ORIGINS}")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("CORS_ALLOWED_ORIGINS is not set"));
    }

    @Test
    void shortSecretStopsStartup() {
        withValid("app.jwt.secret=c2hvcnQ=") // "short"
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("at least 32 bytes"));
    }

    @Test
    void nonBase64SecretStopsStartup() {
        withValid("app.jwt.secret=this is not base64 at all, not even close!!")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("base64"));
    }

    @Test
    void expirationOutsideOneMinuteToOneDayStopsStartup() {
        withValid("app.jwt.expiration=0m").run(context -> assertThat(context).hasFailed());
        withValid("app.jwt.expiration=25h").run(context -> assertThat(context).hasFailed());
    }

    @Test
    void missingCorsOriginsStopsStartup() {
        runner.withPropertyValues("app.jwt.secret=" + STRONG_SECRET, "app.jwt.expiration=60m")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void malformedCorsOriginsStopStartup() {
        for (String bad : List.of("https://support-demo.vercel.app/", "https://*.vercel.app", "*",
                "support-demo.vercel.app", "ftp://example.com", "https://example.com/app")) {
            withValid("app.cors.allowed-origins=" + bad).run(context -> assertThat(context)
                    .as(bad).hasFailed()
                    .getFailure().rootCause().hasMessageContaining("CORS_ALLOWED_ORIGINS"));
        }
    }

    @Test
    void seedAdminIsOptionalButMustBeComplete() {
        withValid().run(context -> assertThat(context.getBean(SeedProperties.class).enabled()).isFalse());
        withValid("app.seed.admin-email=admin@demo.local", "app.seed.admin-password=long-enough-password")
                .run(context -> {
                    SeedProperties seed = context.getBean(SeedProperties.class);
                    assertThat(seed.enabled()).isTrue();
                    assertThat(seed.adminFullName()).isEqualTo("Administrator");
                    assertThat(seed.toString()).doesNotContain("long-enough-password");
                });
        withValid("app.seed.admin-email=admin@demo.local").run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().hasMessageContaining("must be set together"));
        withValid("app.seed.admin-email=admin@demo.local", "app.seed.admin-password=short")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("at least 12 characters"));
        withValid("app.seed.admin-email=admin@demo.local", "app.seed.admin-password=" + "x".repeat(73))
                .run(context -> assertThat(context).hasFailed());
        withValid("app.seed.admin-email=${SEED_ADMIN_EMAIL:}", "app.seed.admin-password=${SEED_ADMIN_PASSWORD:}")
                .run(context -> assertThat(context.getBean(SeedProperties.class).enabled()).isFalse());
    }

    @Test
    void demoDataIsOffByDefaultAndNeedsAPasswordWhenOn() {
        withValid().run(context -> assertThat(context.getBean(DemoProperties.class).enabled()).isFalse());
        withValid("app.demo.enabled=true").run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().hasMessageContaining("DEMO_AGENT_PASSWORD"));
        withValid("app.demo.enabled=true", "app.demo.agent-password=a-demo-password")
                .run(context -> assertThat(context.getBean(DemoProperties.class).toString())
                        .doesNotContain("a-demo-password"));
    }

    @Test
    void aiAndKnowledgeDefaultsMatchTheSchemaAndTheSrs() {
        withValid().run(context -> {
            AiProperties ai = context.getBean(AiProperties.class);
            assertThat(ai.hasApiKey()).isFalse();
            assertThat(ai.embedding().model()).isEqualTo("gemini-embedding-001");
            assertThat(ai.embedding().dimensions()).isEqualTo(768);
            KnowledgeProperties knowledge = context.getBean(KnowledgeProperties.class);
            assertThat(knowledge.maxFileSize().toMegabytes()).isEqualTo(10);
            assertThat(knowledge.chunkSizeTokens()).isEqualTo(500);
            assertThat(knowledge.chunkOverlapTokens()).isEqualTo(50);
        });
    }

    @Test
    void embeddingDimensionsOtherThanTheColumnSizeStopStartup() {
        withValid("app.ai.embedding.dimensions=3072").run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().hasMessageContaining("AI_EMBEDDING_DIMENSIONS must be 768"));
    }

    @Test
    void overlapMustBeSmallerThanTheChunk() {
        withValid("app.knowledge.chunk-size-tokens=100", "app.knowledge.chunk-overlap-tokens=100")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void originWithPortIsAllowed() {
        withValid("app.cors.allowed-origins=http://127.0.0.1:5173").run(context -> assertThat(context).hasNotFailed());
    }
}
