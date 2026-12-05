package com.aisupport.workspace.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Base class for integration tests that need the real database: full application context, Flyway migrations
 * and Hibernate schema validation against a Testcontainers Postgres + pgvector instance.
 * Requires a running Docker daemon (see DEPLOYMENT.md §4 for Colima).
 */
@SpringBootTest  // default MOCK web environment, so the security filter chain is part of the context
@Import(PostgresTestcontainersConfiguration.class)
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {
}
