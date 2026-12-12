package com.aisupport.workspace.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the typed {@code app.*} settings. They are bound and validated at startup, so a missing or
 * malformed environment variable stops the app with a clear message instead of failing on first use.
 *
 * <p>Each setting is added with the task that first reads it. This is a plain {@code @Configuration} (not
 * {@code @ConfigurationPropertiesScan} on the main class), so {@code @WebMvcTest} slices don't need these values.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class, SeedProperties.class,
        DemoProperties.class, AiProperties.class, KnowledgeProperties.class, RagProperties.class})
class ApplicationPropertiesConfig {
}
