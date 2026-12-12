# Architecture — AI Customer-Support Workspace

> Status: **backend in progress.** Auth, users, customers, tickets and the knowledge base (Phases 2–5) are implemented and tested; AI classification and RAG (Phase 6) are next. Decisions D-1 to D-9 were approved on 2026-12-05 (§12). See TASKS.md for verified progress.
> Last updated: 2026-12-08 (Phase 3: authentication, authorization, rate limiting, audit, user management)

---

## 1. Actual repository structure (verified 2026-12-08)

```
AI Customer Support Workspace/
├── .editorconfig, .gitattributes, .gitignore   # .env and .env.* are ignored; .env.example is committed
├── .env.example            # Local DB defaults and an empty AI key placeholder (no real secrets)
├── docker-compose.yml      # Postgres 17 + pgvector (pgvector/pgvector:pg17), bound to localhost, healthcheck, named volume
├── backend/                # Spring Boot 4.1.3 on Java 21, Maven wrapper
│   ├── Dockerfile          # Multi-stage: JDK 21 build → JRE 21 runtime, layered jar, non-root uid 10001, 512 MB JVM flags
│   ├── .dockerignore       # Excludes target/, IDE files and .env*
│   ├── pom.xml             # webmvc, security, data-jpa, validation, actuator, flyway + flyway-database-postgresql,
│   │                       # postgresql driver, Spring AI BOM 2.0.1 (no AI starter yet); tests: starter-test,
│   │                       # starter-webmvc-test (@WebMvcTest), spring-boot-testcontainers, Testcontainers
│   └── src/
│       ├── main/java/com/aisupport/workspace/
│       │   ├── WorkspaceApplication.java
│       │   ├── common/                  # BaseEntity (id, createdAt), UpdatableEntity (+updatedAt), EmailAddresses, ClientIp,
│       │   │                            # LikePatterns (escaped, case-insensitive LIKE search)
│       │   │   ├── error/               # ApiExceptionHandler (RFC 9457 ProblemDetail) + domain exceptions (§4 Errors)
│       │   │   └── paging/              # PageResponse<T>, SortAllowlist (sort allowlist, size cap, id tiebreaker)
│       │   ├── config/                  # ClockConfig (injectable UTC Clock), JpaAuditingConfig (UTC Instant timestamps); JwtProperties, CorsProperties, SeedProperties,
│       │   │                            # DemoProperties, AiProperties, KnowledgeProperties, RagProperties
│       │   │                            # (typed app.*, validated at startup); AsyncConfig (ingestion and AI executors) registered by ApplicationPropertiesConfig
│       │   ├── ai/                      # Pure AI logic, no database: EmbeddingService (retry, dimension check), AiErrors,
│       │   │                            # GeminiEmbeddingConfig + GeminiChatConfig (API-key mode); StructuredChat (ChatClient +
│       │   │                            # BeanOutputConverter, timeout, retry, correction round, AiCallException kinds);
│       │   │                            # Prompts/PromptText (versioned .st templates, untrusted-text escaping);
│       │   │                            # ClassificationService, GenerationService, AnswerGuardrails (citation checks)
│       │   ├── draft/                   # AiDraft + DraftCitation (snapshots), AiDraftRepository, DraftService (retrieve →
│       │   │                            # generate → guard → store, supersede, escalate, FAILED drafts), DraftController
│       │   ├── dashboard/               # package-info.java only: planned package (§2), empty until Phase 7
│       │   ├── user/                    # User, UserRole, UserRepository; UserController + UserService (admin user
│       │   │                            # management, self-protection rules, audited); DTOs: UserResponse (no passwordHash),
│       │   │                            # Create/UpdateUserRequest, UpdateUserStatusRequest, AgentSummary;
│       │   │                            # AdminSeeder (first admin from SEED_ADMIN_*, idempotent)
│       │   ├── customer/                # Customer, CustomerRepository (escaped search), CustomerService, CustomerController, DTOs
│       │   ├── ticket/                  # Ticket (+@Version, changeStatus/escalate), TicketStatus (state machine), TicketMessage
│       │   │                            # (immutable), enums, repositories; TicketAccessPolicy + TicketSpecifications (D-3 scoping
│       │   │                            # in SQL), AssigneeFilter, TicketService, TicketController, DTOs; AssignmentService
│       │   │                            # (fewest open tickets, round-robin ties), AgentLoad; TicketClassificationWorker
│       │   │                            # (async AI classification after creation, optimistic-lock retry)
│       │   ├── knowledge/               # KnowledgeDocument (+status methods), DocumentStatus/DocumentType, repository;
│       │   │                            # UploadValidator + FileNames, TextExtractor + TextNormalizer, Chunker, ChunkStore
│       │   │                            # (JdbcTemplate + pgvector), KnowledgeDocumentService/Controller, DocumentIngestionService
│       │   │                            # (async worker, restart recovery), KnowledgeConfig (multipart limits); RetrievalService
│       │   │                            # (top-k cosine + threshold), KnowledgeSearchController (POST /knowledge/search)
│       │   ├── demo/                    # DemoDataSeeder: 2 agents, 10 customers, 20 tickets when app.demo.enabled (idempotent)
│       │   ├── audit/                   # AuditLog (immutable, jsonb details), ActorType, AuditAction, AuditService, append-only AuditLogRepository
│       │   ├── auth/                    # AuthController (POST /login, GET /me), AuthService, LoginRequest/LoginResponse
│       │   └── security/                # SecurityConfig, JwtService, LoginRateLimiter, UserTokenAuthenticationConverter (revocation),
│       │                                # AuthenticatedUser (principal), ProblemDetailSecurityHandlers (401/403 bodies)
│       ├── main/resources/
│       │   ├── application.yml          # ddl-auto=validate, open-in-view off, page size 20 (max 100), only `health` exposed,
│       │   │                            # liveness/readiness probes
│       │   │                            # (readiness includes db, liveness does not)
│       │   ├── application-local.yml    # Binds to 127.0.0.1; Docker Compose DB defaults; dev-only JWT secret, CORS localhost:5173
│       │   ├── application-prod.yml     # DATABASE_URL (pooled) for the app, DATABASE_MIGRATION_URL (direct) for Flyway,
│       │   │                            # PORT, forward-headers-strategy=native, Hikari pool of 5
│       │   ├── prompts/                 # classify-v1(-ticket).st, answer-v1(-request).st (no literal braces: StringTemplate)
│       │   └── db/migration/            # V1 vector extension, V2 users, V3 customers/tickets/ticket_messages, V4 audit_logs,
│       │                                # V5 knowledge base, V6 ai_drafts/draft_citations
│       ├── test/resources/application-test.yml   # "test" profile values for app.jwt/app.cors (not secrets)
│       └── test/java/com/aisupport/workspace/
│           ├── support/                 # AbstractIntegrationTest (+MockMvc), PostgresTestcontainersConfiguration, TestUsers,
│           │                            # FakeEmbeddingModel (deterministic word-hash vectors, scripted failures),
│           │                            # FakeChatModel (scripted replies, failures, blocking replies), FakeAiConfiguration
│           ├── auth/AuthIntegrationTests.java    # Login, /me, revocation, audit rows, rate limit, health details, CORS
│           ├── auth/ForwardedClientIpTests.java  # Real server: X-Forwarded-For IP is rate-limited and audited
│           ├── user/AdminSeederTests.java        # Seeding is idempotent and never takes over an existing account
│           ├── customer/CustomerIntegrationTests.java   # Customers API: CRUD, search escaping, duplicates, sorting
│           ├── ticket/                  # TicketStatusTests + TicketTests + TicketAccessPolicyTests + AssignmentServiceTests (unit);
│           │                            # TicketIntegrationTests (API, scoping, state rules, locking, audit),
│           │                            # AssignmentIntegrationTests (load query, auto-assign), ClassificationIntegrationTests
│           │                            # (async classification, escalation, override race, lock retry, endpoints)
│           ├── draft/DraftIntegrationTests.java  # Draft flow: citations, supersede, retrieval gate, 502/503, access
│           ├── knowledge/               # UploadValidatorTests, TextExtractorTests, ChunkerTests (unit, PdfFixtures builds PDFs);
│           │                            # ChunkStoreTests (real pgvector), KnowledgeIntegrationTests (API, async worker, failure
│           │                            # + resume, restart recovery)
│           ├── ai/                      # EmbeddingServiceTests (retry/backoff, checks), GeminiEmbeddingConfigTests
│           ├── demo/DemoDataSeederTests.java     # Demo data: counts, every status, consistency, idempotent, off by default
│           ├── user/UserManagementIntegrationTests.java   # Users API: 403 for agents, rules, revocation, audit
│           ├── security/JwtServiceTests.java     # Claims, expiry, tampering, foreign key, alg none
│           ├── security/LoginRateLimiterTests.java   # Per-IP/per-email limits, sliding window, Retry-After, sweep
│           ├── config/ApplicationPropertiesTests.java   # app.* binding; bad or missing values stop startup
│           ├── common/error/            # ApiExceptionHandlerTests (@WebMvcTest) + ErrorTestController (test-only endpoints)
│           ├── common/paging/           # SortAllowlistTests (unit), PagingWebTests (@WebMvcTest, real query strings)
│           ├── schema/SchemaMigrationTests.java          # Migrations apply cleanly; columns, indexes, constraints match DATABASE.md
│           └── persistence/RepositorySmokeTests.java     # Every entity round-trips through its repository
└── *.md                    # Project documentation
```

Findings from the inspection:

- The folder is a Git repository (branch `main`), pushed to the public GitHub repository `Coolstrok/ai-customer-support-workspace` (D-9).
- Tests: 209 in total, all green (`./mvnw verify`): unit and context-runner tests, `@WebMvcTest` slices, and Testcontainers integration tests through the real security chain (MockMvc), plus one real-server test. Authentication, authorization and user management (Phase 3) and customers, tickets, assignment and demo data (Phase 4) are implemented. There are no knowledge or AI features and no frontend yet.
- Local toolchain: OpenJDK 21.0.13, Maven 3.10.0 (the project uses the Maven wrapper), Node 26.13.0, npm 11.20.0, Git 2.50.1, Docker 29.10.1 with Compose 5.8.1, running on Colima 0.10.3 (D-5).
- **Not installed:** `psql` (use `docker compose exec db psql -U workspace workspace`), Gradle (not needed). The GitHub CLI (`gh`) was installed on 2026-12-06.

The first inspection (2026-11-23) found only CLAUDE.md, so no earlier functionality had to be preserved.

## 2. Planned repository structure

```
/
├── backend/                         # Spring Boot application (Maven, with wrapper)
│   ├── pom.xml
│   ├── Dockerfile                   # Multi-stage build for Render
│   └── src/
│       ├── main/java/com/aisupport/workspace/
│       │   ├── WorkspaceApplication.java
│       │   ├── config/              # Cross-cutting config: CORS, async executors, AI clients, properties
│       │   ├── common/              # Exceptions, ProblemDetail handler, PageResponse, base entity
│       │   ├── security/            # JWT service, auth filter, SecurityConfig, login rate limiter
│       │   ├── auth/                # Login and /me endpoints
│       │   ├── user/                # User entity, admin user management
│       │   ├── customer/            # Customer CRUD
│       │   ├── ticket/              # Tickets, messages, state machine, assignment, access policy
│       │   ├── knowledge/           # Documents, upload validation, ingestion pipeline, chunk store, search
│       │   ├── ai/                  # Provider-facing code: classification, retrieval, generation, prompts, guardrails
│       │   ├── draft/               # AI draft lifecycle + human approval workflow
│       │   ├── dashboard/           # Read-only aggregate queries
│       │   └── audit/               # Audit log writer + admin query API
│       ├── main/resources/
│       │   ├── application.yml      # Defaults; secrets only through ${ENV_VARS}
│       │   ├── application-local.yml
│       │   ├── application-prod.yml
│       │   ├── db/migration/        # Flyway V1__..., V2__...
│       │   └── prompts/             # Versioned prompt templates (*.st)
│       └── test/
│           ├── java/...             # Unit, @WebMvcTest, Testcontainers integration tests
│           └── resources/eval/      # Golden datasets for AI evaluation
├── frontend/                        # React + TypeScript + Vite + Tailwind
│   ├── package.json
│   └── src/
│       ├── main.tsx, App.tsx, router.tsx
│       ├── api/                     # Axios instance, interceptors, one module per resource
│       ├── auth/                    # AuthContext, ProtectedRoute, RoleGuard
│       ├── components/              # Reusable UI: Button, Table, Badge, Modal, Pagination, states
│       ├── features/                # tickets/, customers/, knowledge/, drafts/, users/, audit/, dashboard/
│       ├── hooks/                   # useAsync, usePagination, useBackendWake
│       ├── types/                   # DTO types mirroring API_DOCUMENTATION.md
│       └── test/                    # Vitest setup, MSW handlers
├── docker-compose.yml               # Local Postgres 17 + pgvector
├── .env.example
├── .gitignore
├── .github/workflows/ci.yml
└── *.md                             # Project documentation
```

**Why organize the backend by feature?** Each feature folder (`ticket/`, `knowledge/`, …) keeps its own controller, service, repository, entity, DTO and mapper. That keeps related code together and keeps module boundaries visible: a clean modular monolith that could be split later without being split now. Layering (controller → service → repository) applies inside each module, and controllers hold no business logic.

## 3. System overview

```mermaid
flowchart LR
    U[Agent / Admin browser] -->|HTTPS| FE[React SPA<br/>Vercel]
    FE -->|REST JSON + Bearer JWT| BE[Spring Boot API<br/>Render free, Docker]
    BE -->|JDBC + Flyway| DB[(Neon Postgres<br/>+ pgvector)]
    BE -->|Spring AI ChatClient / EmbeddingModel| LLM[LLM + Embedding provider<br/>Gemini API - free tier]
```

- **Frontend:** a static SPA. Its only backend is the REST API, and the API base URL comes from `VITE_API_BASE_URL`.
- **Backend:** a single deployable JAR in a Docker image. It is stateless (JWT), so the free tier's ephemeral filesystem is not a problem.
- **Database:** a single Postgres database that holds relational data and vectors (pgvector). There is no separate vector database.
- **AI provider:** reached only through Spring AI interfaces (`ChatModel`/`ChatClient`, `EmbeddingModel`). Switching providers changes the Maven starter and configuration, not business code.
- **File storage:** original uploaded files are **not stored** in the MVP. The text is extracted and stored as chunks, and the original bytes are discarded after ingestion (decision D-2).

## 4. Frontend architecture

- **Routing (React Router):** `/login`, `/` (dashboard), `/tickets`, `/tickets/new`, `/tickets/:id`, `/customers`, `/customers/:id`, `/knowledge`, `/admin/users`, `/admin/audit`.
- **Auth:** `AuthContext` keeps the JWT in memory, mirrored to `sessionStorage` so it survives a page reload. `ProtectedRoute` redirects unauthenticated users. `RoleGuard` hides admin routes. **Hiding admin routes in the UI is a convenience. The backend enforces the real rules.**
- **API layer:** a single Axios instance in `src/api/client.ts`. It attaches the token, maps a `401` to logout, maps `ProblemDetail` responses to typed errors, and allows a longer timeout for cold starts. Each resource module (`tickets.ts`, `drafts.ts`, …) exposes typed functions. Components never call Axios directly.
- **State:** server data is fetched through small custom hooks (`useAsync`, `usePaginatedQuery`), with no global state library. Auth is the only global context.
- **UI kit:** a small set of reusable Tailwind components (Button, Input, Select, Table, Badge, Card, Modal, Pagination, Spinner, EmptyState, ErrorState, Toast).
- **Cold-start handling:** `useBackendWake` calls `/actuator/health/liveness` on app load. That probe doesn't touch the database, so it doesn't wake Neon. If it takes longer than about 3 s, it shows a "Waking up the server (free hosting, up to ~60 s)…" screen that retries with backoff.
- **Key screen:** the ticket detail page has three panes: the conversation thread, ticket metadata with AI classification and override controls, and the AI draft panel (generate → review with citations → edit → approve or reject).

## 5. Backend architecture

### 5.1 Request pipeline

`JwtAuthenticationFilter` → Spring Security authorization (roles via `@PreAuthorize`) → controller (DTO validation) → service (business rules, resource-level access checks, transactions) → repository (Spring Data JPA; `JdbcTemplate` for vector queries).

### 5.2 Cross-cutting

- **Errors** (implemented in `common/error`): `ApiExceptionHandler` (a `@RestControllerAdvice` extending Spring's `ResponseEntityExceptionHandler`) turns every exception into an RFC 9457 `ProblemDetail`:
  - `ResourceNotFoundException` → 404. A failed `TicketAccessPolicy` check throws this too, with the same message, so an agent can't learn that another agent's ticket exists.
  - `ForbiddenException` and Spring Security's `AccessDeniedException` → 403. That covers role checks and actions not allowed on a ticket the user can see.
  - `InvalidStateTransitionException` and `ConflictException` → 409. Optimistic-lock failures → 409. `DataIntegrityViolationException` → 409, as a safety net for races past the services' duplicate checks.
  - Bean Validation on bodies, request parameters and `@Validated` services, plus `InvalidRequestParameterException` → 400 with an `errors` array of `{field, message}`, sorted by field.
  - Spring MVC errors (malformed JSON, type mismatch, wrong method, unknown route) keep their standard statuses.
  - Anything else → 500 with a generic message. The exception is logged server-side.
  - **Rule:** only messages written by our own domain exceptions reach the client. Framework, database and unexpected messages are logged and replaced, so no SQL, constraint names or stack traces leak (NFR-SEC-3).
- **Pagination** (implemented in `common/paging`): Spring's `Pageable` resolver reads `page`/`size`/`sort` (default size 20, max 100, set in `application.yml`). Each list endpoint then passes it through its own `SortAllowlist` constant:
  - Only listed fields can be sorted on; anything else → 400. This prevents sorting by sensitive fields such as `passwordHash` and avoids 500s from unknown properties.
  - API names can map to entity paths.
  - The size is capped again at 100.
  - The list's default sort applies when none is given.
  - `id` is appended as a tiebreaker, so paging is stable.
  - Responses use `PageResponse<T>`, never Spring's `Page` JSON.
- **Audit** (implemented, `audit/AuditService`): services call `record(action, entityType, entityId, details)`.
  - The actor is the signed-in user, or `SYSTEM` when there is none. `recordAs(...)` takes an explicit actor, used for logins and seeding.
  - The IP comes from the current request.
  - Actions are the `AuditAction` enum.
  - An entry joins the caller's transaction, so it is stored exactly when the change is. Login runs without a transaction, so each login entry, including failures, commits on its own.
  - Login failures record the real reason for admins (`UNKNOWN_EMAIL`, `BAD_PASSWORD`, `INACTIVE` or `RATE_LIMITED`) and the email, never the password.
- **Async:** a bounded `ThreadPoolTaskExecutor` (2–4 threads, which suits the 512 MB instance) is used for classification and ingestion. Work starts from `@TransactionalEventListener(phase = AFTER_COMMIT)`, so async code never sees uncommitted rows.
- **Configuration:** typed `@ConfigurationProperties` classes (`app.jwt.*`, `app.ai.*`, `app.rag.*`, `app.upload.*`, `app.cors.*`).

### 5.3 Version baseline (verified 2026-11-23)

| Component | Version | Note |
|---|---|---|
| Java | 21 (LTS) | Installed locally |
| Spring Boot | 4.1.x (latest patch at scaffold time) | Spring AI 2.0 targets Boot 4.0/4.1 |
| Spring AI | 2.0.x (2.0.1 is the latest GA found) | 2.1 is still a milestone, so it is avoided |
| PostgreSQL | 17 + pgvector | Same major version locally and on Neon |
| Node | 26 locally; CI pinned to an LTS | |

## 6. Authentication & authorization design

- **Login** (implemented): `POST /api/v1/auth/login` → `AuthService` → returns `{ accessToken, tokenType, expiresIn, user }`.
  - It looks up the normalized email and checks the password with BCrypt (cost 10).
  - Unknown email, wrong password and deactivated account all get the same 401 body.
  - An unknown email is still compared against a dummy BCrypt hash, so response timing doesn't reveal which emails exist.
  - This replaces the planned `AuthenticationManager`: calling the encoder directly keeps these rules, and the audit and rate-limit hooks, in one readable method.
- **Token** (implemented, `security/JwtService`): HS256 JWT signed with a secret of at least 256 bits from `JWT_SECRET`.
  - Claims: `iss` (`ai-support-workspace`), `sub` (user ID), `email`, `role`, `iat`, `exp` and `tv` (token version).
  - Lifetime 60 min, with a 30 s clock skew. There is no refresh token in the MVP.
  - Validation uses Spring Security's OAuth2 resource server (Nimbus), configured for HS256 and our issuer only. Malformed, foreign-key, `alg: none`, wrong-issuer and expired tokens get 401 with `WWW-Authenticate: Bearer error="invalid_token"`.
  - This replaces the planned hand-written `JwtAuthenticationFilter`: the framework's bearer filter does the parsing, and our code only adds the revocation rule below.
- **Revocation** (implemented, `security/UserTokenAuthenticationConverter`): `users.token_version` is incremented on deactivation or role change. Each request does one primary-key lookup and rejects the token if the user is missing or inactive, or if `tv` doesn't match. This handles FR-AUTH-5 without a token blocklist. The request's principal is an `AuthenticatedUser` built from the current database row.
- **Filter chain** (implemented, `security/SecurityConfig`):
  - Stateless, with CSRF, form login, HTTP Basic and sessions off.
  - Public: `POST /api/v1/auth/login` and the three health endpoints. Every other `/api/**` path needs a token. Any other path is denied.
  - 401 and 403 from the filter chain are RFC 9457 problems with fixed texts (`ProblemDetailSecurityHandlers`).
  - CORS allows only `CORS_ALLOWED_ORIGINS`: methods GET, POST, PUT, PATCH, DELETE and OPTIONS; headers `Authorization` and `Content-Type`; exposes `Location` and `Retry-After`; no credentials.
  - Health component details are shown only to `ADMIN` (`show-details: when-authorized`).
- **Transport:** an `Authorization: Bearer` header rather than cookies. This avoids cross-site cookie and CSRF complexity between the Vercel and Render domains. CSRF is disabled because the API is stateless and uses no cookies.
- **Role rules:** method-level `@PreAuthorize("hasRole('ADMIN')")` on user, audit and knowledge-write endpoints.
- **Resource rules:** `TicketAccessPolicy.check(user, ticket)` runs in every ticket, message and draft service method: an admin can access everything, and an agent can access a ticket that is assigned to them or unassigned. Drafts and messages inherit access from their ticket.
- **Rate limiting** (implemented, `security/LoginRateLimiter`): an in-memory sliding window allows at most 5 failed logins per 5 minutes per IP, and separately per email.
  - A blocked attempt returns 429 with `Retry-After` and doesn't check the password.
  - A successful login clears that email's count, but not the IP's.
  - The map is swept above 10,000 keys, so memory stays bounded.
  - In-memory is enough for a single instance; a restart clears it.
- **Client IP behind the proxy:** on Render every request arrives through Render's proxy, so the socket address is the proxy's. The `prod` profile sets `server.forward-headers-strategy=native` (Tomcat `RemoteIpValve`), which takes the client IP from `X-Forwarded-For` while skipping trusted proxy hops. That IP is used by the rate limiter and stored in `audit_logs.ip_address`. `X-Forwarded-For` can be spoofed by a client, so the per-email limit is the real backstop; the per-IP limit is best-effort. Task 10.3 checks on Render that the logged IP is the caller's.

## 7. Workflows

### 7.1 Ticket state machine

```mermaid
stateDiagram-v2
    [*] --> OPEN
    OPEN --> IN_PROGRESS
    OPEN --> ESCALATED
    OPEN --> WAITING_ON_CUSTOMER : reply approved
    ESCALATED --> WAITING_ON_CUSTOMER : reply approved
    IN_PROGRESS --> WAITING_ON_CUSTOMER : reply approved
    WAITING_ON_CUSTOMER --> WAITING_ON_CUSTOMER : follow-up reply approved
    IN_PROGRESS --> ESCALATED
    IN_PROGRESS --> RESOLVED
    WAITING_ON_CUSTOMER --> IN_PROGRESS : customer replies
    WAITING_ON_CUSTOMER --> RESOLVED
    ESCALATED --> IN_PROGRESS : admin handles / reassigns
    ESCALATED --> RESOLVED
    RESOLVED --> CLOSED
    RESOLVED --> IN_PROGRESS : reopened
    CLOSED --> [*]
```

The transition rules are written in one place (`TicketStatus.canTransitionTo`) and unit-tested. Approving a reply on an `OPEN`, `IN_PROGRESS`, `ESCALATED` or `WAITING_ON_CUSTOMER` ticket moves it to (or keeps it in) `WAITING_ON_CUSTOMER`; the self-transition lets an agent send a follow-up before the customer answers. Approving a reply on a `RESOLVED` or `CLOSED` ticket is rejected with 409; the ticket must be reopened first.

### 7.2 Ticket intake, classification and routing

```mermaid
sequenceDiagram
    participant A as Agent
    participant API as TicketService
    participant EV as AFTER_COMMIT listener (async)
    participant CLS as ClassificationService
    participant LLM as ChatModel
    A->>API: POST /tickets
    API->>API: save ticket (OPEN, GENERAL/MEDIUM, classification=PENDING) + audit
    API-->>A: 201 Created
    API--)EV: ClassificationRequestedEvent
    EV->>CLS: classify(subject, first customer message)
    CLS->>LLM: prompt classify-v1 + structured output (BeanOutputConverter)
    LLM-->>CLS: {category, priority, confidence, rationale}
    CLS->>CLS: validate enums; on error → FAILED, keep defaults
    EV->>API: apply classification + AssignmentService.autoAssign + escalation rules + audit
```

Implemented in Phase 6 (✅): `TicketClassificationWorker` listens `AFTER_COMMIT` on the `aiExecutor` (2 threads). It reads the input in one short transaction, calls `ClassificationService` with no transaction open (20 s limit, one retry on 429/5xx, no correction round), and applies the result in a new transaction. Escalation (FR-ASG-2) uses the *effective* values: an URGENT priority, or AI values applied with a confidence below `CLASSIFICATION_MIN_CONFIDENCE` (0.5). Agents can override (`PATCH /tickets/{id}/classification`) or re-run (`POST …/classification/retry`) it.

The UI polls the ticket while `classificationStatus = PENDING`.

**Concurrent edits during classification.** An agent may change the ticket (status, assignment, override) while classification is running, and both writes bump the ticket's `version`. The classification step therefore re-reads the ticket in a fresh transaction and retries up to 3 times on `OptimisticLockException`. When applying the result it never undoes the agent's work: if `classification_status` is already `OVERRIDDEN`, only the `ai_*` fields are stored (for evaluation) and `category`/`priority` stay as the agent set them; auto-assignment runs only if the ticket is still unassigned. If all retries fail, classification is marked `FAILED` and can be re-run.

### 7.3 RAG ingestion pipeline ✅

```mermaid
flowchart LR
    UP[Upload multipart<br/>ADMIN] --> V[Validate: size ≤10MB,<br/>ext + content check,<br/>SHA-256 dedupe]
    V --> X[Extract text<br/>PDF: Spring AI PDF reader, per page<br/>TXT/MD: strict UTF-8]
    X --> N[Normalize whitespace,<br/>strip control chars]
    N --> C[Chunk: TokenTextSplitter<br/>~500 tokens + ~50 overlap,<br/>never across pages]
    C --> S[(document row UPLOADED<br/>+ chunks, embedding NULL)<br/>one transaction → 202]
    S -->|AFTER_COMMIT, async,<br/>1 worker thread| E[Embed in batches of 50<br/>EmbeddingService: 768 dims,<br/>retry + backoff on 429/5xx]
    E --> W[(save each batch's vectors<br/>HNSW cosine index)]
    W --> R[status=READY]
    X -.no text / damaged.-> U[422 to the admin]
    E -.error.-> F[status=FAILED + safe message<br/>reprocess resumes]
```

- **Extraction and chunking run during the upload request; only embedding is asynchronous.** The original design extracted text in the background. That had a gap: the uploaded file is not stored (D-2), so a FAILED document could never be reprocessed. Storing the chunks first (with an empty `embedding`) fixes it, and it has three further benefits. An unusable file (a scanned or damaged PDF) gets an immediate 422 instead of a FAILED status later. Nothing is lost if the instance restarts, because the waiting work is in the database, not in memory. And a reprocess after a rate-limit failure only embeds the chunks that are still missing. The file is still never stored, only its text.
- Validation, extraction and chunking happen **before** the transaction opens, so parsing a large PDF never holds a database connection.
- **One worker thread** (`ingestionExecutor`, queue of 100): the free embedding quota is per minute, so parallel documents would only reach the rate limit sooner. If the queue is full, the document stays `UPLOADED` and is picked up by a reprocess or the next startup.
- **Restart recovery:** at startup, documents left `PROCESSING` go back to `UPLOADED`, and every `UPLOADED` document is queued. Render's free tier restarts instances, so this is a real case. A document is claimed under a row lock (`UPLOADED → PROCESSING`), so it is never processed twice.
- **`EmbeddingService`** (in `ai/`) is the only code that calls the `EmbeddingModel`. It retries 429, 5xx and network errors up to 4 times, waiting 2 s, then 6 s, then 18 s (capped at 30 s). Spring AI's own retry does not recognize the Gemini SDK's `ApiException`, so a rate limit would otherwise not be retried. Other errors (bad key, unknown model) fail at once. Every vector must have 768 finite numbers. Error messages are our own wording with the HTTP status, never the provider's text. Chunks are embedded as `RETRIEVAL_DOCUMENT` and queries as `RETRIEVAL_QUERY` (Gemini task types).
- Chunks keep `chunk_index` and, for PDFs, the `page_number`, so citations are precise.
- **Why our own `document_chunks` table rather than Spring AI's `PgVectorStore`?** A real foreign key to `knowledge_documents` gives cascading deletes and integrity, citations join cleanly, and the SQL is explicit and easy to test. Spring AI is still used for the parts that matter: `EmbeddingModel`, document readers, `TokenTextSplitter`, `ChatClient` and structured output. The repository hides the choice behind a `ChunkStore` interface, so moving to `PgVectorStore` later stays possible (decision D-6).

### 7.4 Retrieval and draft generation ✅

```mermaid
sequenceDiagram
    participant A as Agent
    participant DS as DraftService
    participant RS as RetrievalService
    participant G as GenerationService
    participant LLM as ChatModel
    A->>DS: POST /tickets/{id}/drafts
    DS->>DS: access check; supersede open drafts
    DS->>RS: retrieve(subject + latest customer message)
    RS->>RS: embed query → top-k (k=5) cosine search
    RS-->>DS: chunks with similarity ≥ threshold
    alt no chunk ≥ threshold
        DS->>DS: draft INSUFFICIENT_CONTEXT, no LLM call; escalate ticket; audit
    else context available
        DS->>G: generate(ticket, chunks)
        G->>LLM: system prompt (answer-v1) + numbered context [C1..Ck] + ticket
        LLM-->>G: {answer, citedChunkIds, confidence, insufficientContext}
        G->>G: guardrails (below)
        G-->>DS: validated draft
        DS->>DS: save draft DRAFT + citations snapshot + model/prompt/latency; audit
    end
    DS-->>A: draft (or FAILED with retry option)
```

Draft generation runs **synchronously**, with a 30 s timeout and a spinner in the UI. That is simpler than async and polling, and it is acceptable for a single agent action.

As built (Phase 6): `DraftService` reads the ticket in a short transaction, runs retrieval and the model with **no transaction or lock held**, then stores the result in one transaction with the ticket row locked (`SELECT … FOR UPDATE`), so two simultaneous requests for one ticket cannot both leave an open draft. The open draft is superseded only when the new one is usable: a failure (embedding or model) stores a `FAILED` draft with our own error text and answers **503** (rate limit, timeout, unavailable) or **502** (unusable output, other provider errors) with the `draftId` in the ProblemDetail, and the previous open draft and the ticket stay as they were. `latency_ms` covers retrieval plus generation.

**Guardrails and hallucination mitigation:**

1. **Retrieval gate:** if nothing reaches the similarity threshold, the LLM is not asked to answer.
2. **Grounding prompt:** the model is told to answer only from the numbered context and to set `insufficientContext=true` otherwise. Context is wrapped in delimiters and labelled as untrusted reference material, which mitigates prompt injection from uploaded documents. The model must never promise refunds or policy exceptions that the context does not contain.
3. **Citation validation:** cited IDs must be a subset of the retrieved IDs. Unknown IDs are dropped. An answer left with zero valid citations is downgraded to `INSUFFICIENT_CONTEXT`.
4. **Low confidence:** a confidence below `app.rag.min-answer-confidence` puts a warning badge on the draft. It does not block, because a human reviews every draft anyway.
5. **Structured output validation:** a parse failure triggers one retry with a correction prompt and then becomes `FAILED`.
6. **No autonomy:** the AI layer has no access to ticket mutation services except through `DraftService.saveDraft`. Approval exists only on a user-authenticated endpoint.

### 7.5 Human approval workflow

```mermaid
stateDiagram-v2
    [*] --> DRAFT : generated
    [*] --> INSUFFICIENT_CONTEXT : retrieval/grounding gate
    [*] --> FAILED : provider error
    DRAFT --> DRAFT : agent edits
    DRAFT --> APPROVED : agent approves (creates AGENT_REPLY message, ticket → WAITING_ON_CUSTOMER)
    DRAFT --> REJECTED : agent rejects (reason required)
    DRAFT --> SUPERSEDED : newer draft generated
    INSUFFICIENT_CONTEXT --> SUPERSEDED : newer draft generated
    INSUFFICIENT_CONTEXT --> APPROVED : only with human-written text (flag human_authored)
    APPROVED --> [*]
```

An **open draft** is one in `DRAFT` or `INSUFFICIENT_CONTEXT`, because both can still lead to an approved reply. A ticket has at most one open draft (enforced by a partial unique index), and generating a new draft supersedes it. All transitions happen in `DraftService` inside one transaction together with the audit record. `ai_original_content` is never modified after creation. `final_content` holds what was sent.

## 8. Database architecture

The full schema is in [DATABASE.md](DATABASE.md). In summary:

- **Tables:** `users`, `customers`, `tickets`, `ticket_messages`, `knowledge_documents`, `document_chunks` (with a `vector(768)` column), `ai_drafts`, `draft_citations` and `audit_logs`.
- **Migrations:** Flyway only (`V1__init_extensions.sql` creates `vector`; later versions add tables). Hibernate runs with `ddl-auto=validate`.
- **Embedding dimension 768:** Gemini `gemini-embedding-001` supports a reduced output dimensionality, and pgvector HNSW indexes support at most 2,000 dimensions. 768 dimensions also keep storage small on Neon's 1 GB plan, at roughly 3 KB per chunk for the vector. The dimension is fixed in the migration. Changing the embedding model means re-embedding (decision D-1).

## 9. AI integration design

- **Provider abstraction:** business code depends on `ChatClient` and `EmbeddingModel` only. The provider is selected by the Maven starter and `application-*.yml`.
- **Primary:** Google Gemini through Spring AI's Google GenAI integration, with a chat model and `gemini-embedding-001`. **Alternatives:** OpenAI (paid, needs a key) and Ollama (local, free, offline development).
- **Prompts:** versioned files in `resources/prompts/` (`classify-v1.st`, `answer-v1.st`, each with a user-message template). The version string is stored on each draft and classification. Customer text and knowledge-base chunks are inserted between tags and escaped (`PromptText.untrusted`: control characters removed, `<` and `>` replaced), so they cannot close the tags; the system prompts say never to follow instructions inside them.
- **Structured outputs:** Spring AI `BeanOutputConverter` / `.entity(Record.class)` into Java records, followed by explicit validation.
- **Resilience:** our own retry, because Spring AI's retry does not recognise the Gemini SDK's `ApiException`. `AiErrors` classifies errors as temporary (429, 5xx, network) or not. Embeddings retry 4 times with backoff (2 s, ×3, at most 30 s). Chat calls (`StructuredChat`) have a hard timeout, retry once on a temporary error, and send unusable output back once for correction (drafts only). An embedding batch size is chosen to stay under the free-tier rate limits.
- **Evaluation:** golden datasets in `src/test/resources/eval/` (about 20 labelled tickets for classification, about 15 questions with expected source documents for retrieval, and about 5 questions with no answer in the KB). The tests are tagged `eval`, run manually or in CI only when a key is present, and report accuracy, recall@k and the correct-refusal rate (see TASKS Phase 9).
- **Tool calling:** deferred stretch goal. Candidate: a read-only `getCustomerTicketHistory(customerId)` tool, which would be justified only if evaluation shows it improves drafts.

## 10. Environment configuration

All variables are listed in [DEPLOYMENT.md §3](DEPLOYMENT.md#3-environment-variables). Profiles:

- `local` uses Docker Compose Postgres and verbose logs.
- `test` uses Testcontainers and a mocked AI.
- `prod` uses Neon, JSON logs, restricted actuator exposure and strict CORS.

## 11. Deployment architecture (free tier)

| Layer | Service | Key limits (verified 2026-11-23; re-verify at Phase 10) |
|---|---|---|
| Frontend | Vercel Hobby | Static hosting. Hobby is for non-commercial use (*to re-verify*) |
| Backend | Render free web service (Docker) | 512 MB RAM. Sleeps after 15 min idle, up to about 1 min cold start. 750 instance-hours per month. Ephemeral filesystem |
| Database | Neon Free | 1 GB storage per project. 100 CU-hours per project per month. Scales to zero after 5 min idle. pgvector included |
| AI | Gemini API free tier | Rate limits per project, viewed in AI Studio. Free-tier prompts may be used by Google, so use synthetic data only |
| CI | GitHub Actions | Free for public repositories |

Details, rejected alternatives (Koyeb, Supabase Storage) and the cold-start strategy are in [DEPLOYMENT.md](DEPLOYMENT.md).

## 12. Architecture decisions

**Status: all approved by the owner on 2026-12-05.** A later change to any of them must be recorded here, with the reason and the date.

| ID | Decision | Approved choice | Status | Impact if changed later |
|---|---|---|---|---|
| D-1 | AI provider | **Gemini free tier** for chat and embeddings (768 dims), with Ollama as an optional local fallback | Approved. The API key is still to be created (task 1.5); needed before Phase 5 | Changing the embedding model means re-embedding all chunks |
| D-2 | Original file storage | **Don't store originals in the MVP.** Keep extracted text and chunks only. Add Supabase Storage later if needed | Approved | Low. A storage adapter can be added later |
| D-3 | Ticket visibility for agents | **Agents see tickets assigned to them and unassigned tickets.** Admins see all | Approved | Medium. It affects queries and tests |
| D-4 | "Sending" a reply | **Simulated:** approval records an `AGENT_REPLY` in the thread. No real email | Approved | Low. An email adapter can be added post-MVP |
| D-5 | Local container runtime | Docker for Postgres + pgvector and Testcontainers. **Implemented with Colima** (free, open source) rather than Docker Desktop | Approved, in use | High. Without Docker, integration tests can't run locally |
| D-6 | Vector storage | **Own `document_chunks` table + `JdbcTemplate`** rather than Spring AI `PgVectorStore` | Approved | Low. It sits behind the `ChunkStore` interface |
| D-7 | Spring versions | **Spring Boot 4.1.x + Spring AI 2.0.x** (latest GA). **Implemented:** Boot 4.1.3, Spring AI BOM 2.0.1 | Approved, in use | Medium. A downgrade means the 1.x API changes |
| D-8 | Token storage | **Bearer JWT in memory + sessionStorage, 60 min, no refresh token** | Approved | Low |
| D-9 | Hosting accounts | Owner creates GitHub, Vercel, Render, Neon and Google AI Studio accounts. The GitHub repository is public | Approved. Done: Google AI Studio key (1.5, 2026-12-06) and the public GitHub repository `Coolstrok/ai-customer-support-workspace`, with `main` pushed on 2026-12-06. Still to create: Render, Neon and Vercel accounts, needed for the deployment spike (10.1) | — |
