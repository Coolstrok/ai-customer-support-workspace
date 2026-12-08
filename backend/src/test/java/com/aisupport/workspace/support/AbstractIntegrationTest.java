package com.aisupport.workspace.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Base class for integration tests that need the real database: full application context, Flyway migrations
 * and Hibernate schema validation against a Testcontainers Postgres + pgvector instance, plus MockMvc through
 * the real security filter chain. Requires a running Docker daemon (see DEPLOYMENT.md §4 for Colima).
 *
 * <p>Every subclass uses exactly this configuration, so Spring reuses one context (and one container) for all.
 */
@SpringBootTest  // default MOCK web environment, so the security filter chain is part of the context
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, TestUsers.class, FakeAiConfiguration.class})
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {
}
