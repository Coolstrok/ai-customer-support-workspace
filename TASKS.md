# TASKS — AI Customer-Support Workspace

> Rules (CLAUDE.md §6): a task is checked **only after verification** (tests run and the build passes). Code that has merely been generated does not count. Implement one task or one tightly related group at a time, and update this file after verifying.

**Legend:** `[ ]` pending · `[~]` in progress / awaiting approval · `[x]` done and verified · `[!]` blocked (reason given)
**Task format:** **ID** Task — *deps* · **Deliverable** · **Verify**

---

## Current progress

- ✅ **Phase 0 complete.** Repository and toolchain inspection and initial research are recorded.
- **Phase 1 partially complete.** Planning documents are drafted. Decisions D-1 to D-9 were approved on 2026-12-05 (1.4). Docker and Compose are verified through Colima. The Gemini free-tier key is set up and verified (1.5). Still pending: owner sign-off on the drafted documents (1.1–1.3) and the Render, Neon and Vercel accounts (D-9, needed for 10.1). The GitHub repository is created and `main` is pushed (2026-12-06).
- ✅ **Phase 2 complete.** Tasks 2.1–2.11 are verified. Flyway V1–V4 create the users, customers, tickets, ticket_messages and audit_logs tables. JPA entities and repositories map onto them and pass Hibernate schema validation. Errors return RFC 9457 `ProblemDetail`, and lists use `PageResponse` with a sort allowlist. Typed `app.jwt`/`app.cors` settings are validated at startup. The production Docker image builds and runs within 512 MB. All 62 tests are green.
- ✅ **Phase 3 complete** (2026-12-08). JWT login and `/me`, token revocation, login rate limiting, audit logging, the seed admin, and the admin user API. All 119 tests are green.
- ✅ **Phase 4 complete** (2026-12-08). Customers API, the ticket state machine with access scoping, assignment, escalation, messages, auto-assignment (called from 6.3) and demo data. 209 tests were green.
- ✅ **Phase 5 complete** (2026-12-08). Knowledge-base upload with content validation, PDF/TXT/MD extraction, chunking with overlap, Gemini embeddings with retry, pgvector storage, an async worker with reprocess and restart recovery, and 7 sample documents ingested with the real key. All 263 tests are green.
- **Next implementation step.** Phase 6, AI classification and RAG (retrieval, grounded drafts with citations). The deployment spike (10.1) can start as soon as the Render and Neon accounts exist.

---

## Schedule (15 working days ≈ 3 weeks; days 16–18 are buffer)

| Day | Work | Milestone |
|---|---|---|
| 1 | Phase 0–1 approval, Phase 2 (2.1–2.8) | Backend boots against local Postgres |
| 2 | Phase 2 (2.9–2.11), **deployment spike 10.1–10.3** | Health endpoint live on Render + Neon (de-risks Phase 10 early) |
| 3 | Phase 3 | JWT auth and roles tested |
| 4–5 | Phase 4 + frontend foundation (8.1–8.6) | Tickets and customers through the API, login UI |
| 6 | Phase 6A classification (needs only Phase 4) + ticket UI (8.7–8.9) | Tickets auto-classified |
| 7–8 | Phase 5 | Documents ingested into pgvector |
| 9–10 | Phase 6B–6C | Cited drafts and insufficient-context handling |
| 11 | Phase 7 | Approval workflow end to end (API) |
| 12–13 | Phase 8 (8.10–8.17) | Full UI |
| 14 | Phase 9 | Test, security and evaluation pass |
| 15 | Phase 10 (10.4–10.10) + Phase 11 | Live, verified, documented |

**If the timeline slips, cut in this order:** 6D (tool calling) → 8.16 per-agent dashboard breakdown → 8.15 audit UI (keep the API) → 9.14 E2E test → 4.10 customer ticket history.

---

## ✅ Phase 0 — Repository inspection & planning

- [x] **0.1** Inspect the repository, toolchain and Git status — · **Deliverable:** inspection findings in ARCHITECTURE.md §1 · **Verify:** done 2026-11-23. Only CLAUDE.md existed. Not a Git repository. JDK 21, Maven 3.10, Node 26 present. Docker absent
- [x] **0.2** Check current free-tier limits for Render, Neon, Koyeb, Supabase and Gemini, and the Spring AI versions — · **Deliverable:** DEPLOYMENT.md §2 · **Verify:** sources linked (Vercel and the official Gemini numbers are still to be re-verified, see 10.0)

## Phase 1 — Requirements & architecture

- [~] **1.1** Draft SRS.md — *0.1* · **Deliverable:** SRS with requirement IDs · **Verify:** owner approval
- [~] **1.2** Draft ARCHITECTURE.md, DATABASE.md and API_DOCUMENTATION.md — *1.1* · **Verify:** owner approval
- [~] **1.3** Draft DEPLOYMENT.md, README.md and TASKS.md — *1.1* · **Verify:** owner approval
- [x] **1.4** Owner resolves decisions D-1 … D-9 (ARCHITECTURE.md §12), and the docs are updated to match — *1.1–1.3* · **Verify:** decisions recorded as "Approved" in ARCHITECTURE.md. · **Result:** all nine approved by the owner on 2026-12-05 and recorded in ARCHITECTURE.md §12 and SRS §9. D-5 is implemented with Colima and D-7 with Boot 4.1.3 / Spring AI 2.0.1; the D-1 key and D-9 accounts are still to be created
- [x] **1.5** Owner sets up prerequisites: Docker installed (D-5), Gemini API key created (D-1) — *1.4* · **Verify:** `docker run hello-world` works; the key is stored in a local `.env`, never committed. · **Result:** Docker and Compose verified using Colima. Gemini free-tier key stored as `AI_PROVIDER_API_KEY` in the git-ignored `.env` (2026-12-06). Checks: model list HTTP 200; `gemini-embedding-001` returns 768 dimensions with `outputDimensionality: 768`; `gemini-3.5-flash-lite` generates text. Note: `gemini-2.5-*` models are closed to new keys, so the chat model must be a 3.x model.

## Phase 2 — Database & backend foundation

- [x] **2.1** `git init`, `.gitignore` (Java, Node, `.env`, IDE files), `.env.example`, `.editorconfig` — *1.4* · **Verify:** `git status` clean after the first commit; `.env` is ignored
- [x] **2.2** `docker-compose.yml` with the `pgvector/pgvector` Postgres 17 image, a named volume and a healthcheck — *1.5* · **Verify:** `docker compose up -d`; `CREATE EXTENSION vector` succeeds. · **Result:** Verified with Compose healthcheck and a pgvector distance query.
- [x] **2.3** Scaffold the Spring Boot 4.1.x Maven project in `backend/` with the Maven wrapper. Dependencies: web, security, data-jpa, validation, actuator, flyway, postgresql, Spring AI BOM 2.0.x (no AI starter yet) — *2.1* · **Verify:** `./mvnw -B verify` passes. · **Result:** Verified with Spring Boot 4.1.3 and Spring AI BOM 2.0.1.
- [x] **2.4** Feature package skeleton (ARCHITECTURE.md §2), `application.yml`/`-local`/`-prod`, typed `@ConfigurationProperties` — *2.3* · **Verify:** the app starts with the `local` profile. · **Result:** `JwtProperties` (`app.jwt`) and `CorsProperties` (`app.cors`) are bound and validated at startup. A missing, weak or non-base64 secret, an expiration outside 1 min–24 h, or a malformed origin stops the app with an error naming the env var. `ApplicationPropertiesTests` has 10 context-runner tests. The `prod` profile adds `forward-headers-strategy=native` and a Hikari pool of 5. The `auth`, `knowledge`, `ai`, `draft` and `dashboard` packages exist as `package-info.java`. The local profile started and readiness returned 200 (2026-12-06). `app.ai`, `app.rag` and `app.upload` are added with their consumers (5.6, 5.10, 6.x, 5.2), so no settings exist that nothing reads.
- [x] **2.5** Flyway V1 (vector extension), V2 (users), V3 (customers, tickets, ticket_messages), V4 (audit_logs). `ddl-auto=validate` — *2.2, 2.4* · **Verify:** migrations apply on a fresh DB; the schema matches DATABASE.md. · **Result:** verified 2026-12-05. `SchemaMigrationTests` (18 tests) applies V1–V4 to a fresh Testcontainers database and checks every column (name, type, nullability, order), the indexes, defaults, CHECK/UNIQUE/FK constraints and the message cascade; a deliberate column change made it fail. The local Compose database also migrated to v4 and the app started. Additions beyond the original DATABASE.md, now documented there: `tickets.status` defaults to `OPEN`, and customer emails must be lower-case
- [x] **2.6** `BaseEntity` (id, createdAt, updatedAt via JPA auditing), JPA entities and repositories for users, customers, tickets, messages and audit — *2.5* · **Verify:** the app starts with schema validation passing. · **Result:** verified 2026-12-05. `BaseEntity` (id, createdAt) is used by the append-only tables and `UpdatableEntity` adds updatedAt for the mutable ones; auditing stores UTC `Instant`s. The app starts with `ddl-auto=validate` against the local Compose DB and in tests; renaming one mapped column made startup fail, so validation is effective. `TicketMessage` and `AuditLog` are `@Immutable`, and `AuditLogRepository` has no delete method (FR-AUD-3). `ticket_messages.draft_id` is a plain ID until the drafts entity exists (6.7)
- [x] **2.7** Global exception handling: `ProblemDetail` advice, domain exceptions (NotFound, Conflict, InvalidStateTransition, Forbidden), validation error mapping — *2.4* · **Verify:** `@WebMvcTest` tests for each error type · **Result:** `common/error/ApiExceptionHandler` plus five exceptions. `ApiExceptionHandlerTests` (15 `@WebMvcTest` tests) checks each status, title and detail, the `errors` array for body, parameter and sort validation, and that no secrets, constraint names or framework messages leak. A mutation check (leaking the DB message) failed the expected test. Needs `spring-boot-starter-webmvc-test` (Boot 4 split the test slices).
- [x] **2.8** `PageResponse<T>` DTO and pagination/sort sanitizing (max size 100, sort-field allowlist) — *2.4* · **Verify:** unit test · **Result:** `common/paging/PageResponse` and `SortAllowlist` (allowlist with aliases, size cap, default sort, `id` tiebreaker). `SortAllowlistTests` has 10 unit tests; `PagingWebTests` has 4 `@WebMvcTest` tests using real query strings. `./mvnw verify`: 52 tests, 0 failures (2026-12-06).
- [x] **2.9** Testcontainers base class (`pgvector/pgvector` image) and a repository smoke test — *2.6* · **Verify:** `./mvnw verify` runs the integration test green. · **Result:** verified 2026-12-05. `AbstractIntegrationTest` + `PostgresTestcontainersConfiguration`; `RepositorySmokeTests` (5 tests) round-trips every entity (email normalization, defaults, auditing timestamps, token revocation, ticket relations, optimistic-lock version, thread order, jsonb details). `./mvnw verify`: 23 tests, 0 failures. Colima needs `DOCKER_HOST` and `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE` (DEPLOYMENT.md §4)
- [x] **2.10** Actuator: expose only `health`, with DB details for admins only; enable the liveness/readiness probe groups (liveness excludes the DB) — *2.4* · **Verify:** `GET /actuator/health` → `UP`; `GET /actuator/health/liveness` → `UP` with the DB stopped. · **Result:** Liveness stays UP and readiness returns 503 when PostgreSQL stops (verified earlier). `show-details: when-authorized` with role `ADMIN`: `AuthIntegrationTests` shows `components.db` for an admin token, and no components for an agent or an anonymous caller (2026-12-08).
- [x] **2.11** Backend `Dockerfile` (multi-stage, JRE 21, non-root user, JVM memory flags) — *2.3* · **Verify:** a local image builds and runs if Docker is available. Otherwise mark it pending verification in CI or on Render · **Result:** The image built on Colima (classic builder, arm64, about 550 MB). Run with `prod`, `--memory=512m` and `PORT=10000` against the Compose DB: ready in about 6 s, about 209 MB used, liveness and readiness `UP`, other paths 403, user `app` (uid 10001). Missing or bad `JWT_SECRET` or `CORS_ALLOWED_ORIGINS` stops startup with a named error, and the secret never appears in the logs. The amd64 build on Render is checked in 10.1.

## Phase 3 — Authentication & authorization

- [x] **3.1** `SecurityConfig`: stateless, CSRF off, CORS from config, public `/auth/login` and `/actuator/health` — *2.10* · **Verify:** an unauthenticated request to a protected path returns 401 (test) · **Result:** Uses Spring Security's OAuth2 resource server (bearer JWT). Paths outside `/api` and health are denied. 401 and 403 are ProblemDetail. Tests cover no-token 401 with `WWW-Authenticate`, a signed-in request to `/actuator/env` → 403, and CORS preflight from an allowed origin → 200 and from another origin → 403.
- [x] **3.2** `JwtService` (HS256, claims sub/email/role/tv, expiry), secret from env with a minimum length check at startup — *3.1* · **Verify:** unit tests for issue, parse, expired and tampered tokens · **Result:** Nimbus HS256 with `iss` and a 30 s skew. The secret check is from 2.4. `JwtServiceTests` (7): claims, valid inside the skew, expired, tampered payload, foreign key, `alg: none`, garbage.
- [x] **3.3** `JwtAuthenticationFilter`, including the `token_version` and `active` check — *3.2* · **Verify:** tests for a valid token, an expired token, and a token rejected after deactivation · **Result:** Implemented as `UserTokenAuthenticationConverter` on the framework's bearer filter, not a hand-written filter (ARCHITECTURE §6). Tests: valid token → 200; token rejected after deactivation and after a role change, with a new token working; malformed token → 401 `invalid_token`; expiry in `JwtServiceTests`. A mutation check (removing the `tv` check) failed the role-change test.
- [x] **3.4** `POST /auth/login` (BCrypt, generic error) and `GET /auth/me` — *3.3* · **Verify:** controller and integration tests · **Result:** `AuthIntegrationTests` (16, real DB). Login returns a token and a user with no hash. Email is case- and whitespace-insensitive. Wrong password, unknown email and deactivated account give byte-identical 401s. A password over BCrypt's 72-byte limit is a plain 401. Blank fields → 400. `./mvnw verify`: 85 tests, 0 failures (2026-12-08).
- [x] **3.5** Login rate limiter (5 failures per 5 min per IP and per email → 429). Client IP is resolved from `X-Forwarded-For` via `server.forward-headers-strategy=native` in `prod` — *3.4* · **Verify:** unit test; a test with `X-Forwarded-For` set shows that IP being counted · **Result:** `LoginRateLimiterTests` (7, fixed clock). `AuthIntegrationTests`: 5 failures block even the right password with 429 + `Retry-After`, and a success resets the email. `ForwardedClientIpTests` (real Tomcat, native strategy): 5 failures from forwarded IP 203.0.113.50 → 429 for a new email from that IP, a different forwarded IP is not blocked, and the audit rows store the forwarded IPs. Checked live on the local profile: 401 ×5, then 429.
- [x] **3.6** `AuditService` and audit logging of login success and failure (FR-AUD-1) — *2.6, 3.4* · **Verify:** an integration test asserts the audit rows · **Result:** `AuditService` + `AuditAction`. Tests assert the success row (actor, entity, IP) and failure rows with reasons `BAD_PASSWORD`, `UNKNOWN_EMAIL` (null actor), `INACTIVE` and `RATE_LIMITED`, and that no password text appears in any `details`.
- [x] **3.7** Seed admin from `SEED_ADMIN_*` env vars when no admin exists — *3.4* · **Verify:** test that it is idempotent · **Result:** `AdminSeeder` (an `ApplicationRunner`) + `SeedProperties`: both variables or neither; password 12 chars to 72 bytes; masked in `toString`. `AdminSeederTests` (4): created once then `ADMIN_EXISTS`, skipped when an admin exists or when unconfigured, and never takes over an existing agent's email. Audited as `USER_CREATED` by `SYSTEM`. The local profile seeds `admin@demo.local`. `./mvnw verify`: 102 tests, 0 failures (2026-12-08).
- [x] **3.8** User management API (admin): list, create, update role, activate/deactivate, `/users/agents`. Role change or deactivation bumps `token_version`. An admin cannot deactivate themselves — *3.4, 3.6* · **Verify:** tests including an agent receiving 403 and an admin attempting self-deactivation (409) · **Result:** `UserController` + `UserService`, plus `GET /users/{id}` (needed for the `Location` header and an edit screen). Admins also cannot change their own role (409), which keeps at least one active admin. `UserManagementIntegrationTests` (17): 403 for an agent on every admin endpoint, 401 anonymous, list filters/paging/sort allowlist, 404, create → 201 and the user can sign in, duplicate → 409 case-insensitively, validation 400s, role change revokes tokens while a rename does not, self role change and self-deactivation → 409, deactivate/reactivate (old token stays revoked), agent dropdown, audit rows without passwords. A mutation check (removing `@PreAuthorize`) failed the 403 test. `./mvnw verify`: 119 tests, 0 failures (2026-12-08).
- [x] **3.9** Update API_DOCUMENTATION.md (mark auth and users ✅) — *3.8* · **Result:** Auth and Users sections marked ✅, with the 401/429 behavior, validation rules, self-protection rules and audit actions.

## Phase 4 — Customer & ticket management

- [x] **4.1** Customer CRUD and search API (FR-CUS-1..3) — *3.8* · **Verify:** service unit tests, controller tests, duplicate email returns 409 · **Result:** `CustomerController`/`CustomerService` for both roles. Search covers name, email and company, case-insensitively, with `%` and `_` matched literally (`LikePatterns`). Sort allowlist: `name` (default), `email`, `company`, `createdAt`. Verified with `CustomerIntegrationTests` (10, MockMvc + real DB) rather than mocked service unit tests: the rules are in queries and constraints, which mocks cannot exercise. Covers duplicate → 409 case-insensitively on create and update, validation 400s, 404, PUT replaces optional fields, and anonymous → 401.
- [x] **4.2** `TicketStatus` state machine (`canTransitionTo`), including the `WAITING_ON_CUSTOMER` → `WAITING_ON_CUSTOMER` self-transition for follow-up replies — *2.6* · **Verify:** a parameterized unit test of every allowed and disallowed transition · **Result:** `TicketStatus.canTransitionTo` plus `Ticket.changeStatus` and `Ticket.escalate`, which replace the raw `setStatus`. `changeStatus` stamps `resolvedAt` on resolution and clears it on reopen. `TicketStatusTests` checks all 36 pairs against a hand-written table; `TicketTests` (3).
- [x] **4.3** `TicketAccessPolicy` (D-3); an access failure is reported as 404 — *3.3* · **Verify:** unit tests for admin, assignee, unassigned and another agent's ticket (→ 404) · **Result:** `TicketAccessPolicyTests` (5): admin, assignee, unassigned, another agent's ticket. An inaccessible ticket gives the same `Ticket 42 not found` as a missing one.
- [x] **4.4** Create ticket with its initial CUSTOMER message, classification `PENDING`, and an audit entry — *4.1, 4.3* · **Verify:** integration test · **Result:** `POST /tickets` → 201: OPEN, GENERAL/MEDIUM, PENDING, unassigned, version 0, the first CUSTOMER message, `created_by` = caller, `TICKET_CREATED` audit. Unknown customer → 404; blank fields → 400 (`TicketIntegrationTests`, 21 tests via MockMvc + real DB).
- [x] **4.5** List tickets with filters, search, pagination, and agent scoping applied in the query — *4.4* · **Verify:** a repository test proves an agent never sees other agents' tickets · **Result:** JPA Specifications (`TicketSpecifications.accessibleBy` applies D-3 in SQL, so counts and pages are scoped too), with filters for status, priority, category, `assignee=me|unassigned|{id}` and free text over the subject and the customer's name and email. Sort: `createdAt` (default desc), `updatedAt`, `subject`; priority and status aren't sortable because they're stored as text. Tests prove an agent sees only their own and unassigned tickets (total 2 of 3), even when filtering by another agent's ID. A mutation check (removing `accessibleBy`) failed that test.
- [x] **4.6** Ticket detail, status change (optimistic locking via `version`), assignment rules, manual escalation — *4.2–4.5* · **Verify:** tests for an invalid transition (409), a stale version (409), and an agent assigning a ticket to someone else (403) · **Result:** Responses are flushed first, so the returned `version` is the new one and works for the next change. Tests: invalid transition → 409; stale version → 409 on status and assignment; agent assigning to someone else → 403; agent takes and releases a ticket; admin → inactive user 400; `ESCALATED`/`WAITING_ON_CUSTOMER` via `PATCH /status` → 400; only admins leave `ESCALATED` (agent 403); escalate with reason, again → 409, blank → 400; another agent's ticket → 404 on all 7 endpoints.
- [x] **4.7** Messages: list and add `CUSTOMER`/`INTERNAL_NOTE` (the `AGENT_REPLY` type is rejected) — *4.6* · **Verify:** tests; a customer message on a `WAITING_ON_CUSTOMER` ticket moves it to `IN_PROGRESS` · **Result:** Tests cover oldest-first order and note authors. `AGENT_REPLY` → 400 with nothing stored. A customer message on a WAITING ticket → `IN_PROGRESS`, audited with reason `CUSTOMER_REPLIED`; an internal note doesn't change the status. A closed ticket rejects customer messages (409) but accepts notes.
- [x] **4.8** `AssignmentService.autoAssign` (fewest open tickets, tie broken by round-robin) — *4.6* · **Verify:** unit tests · **Result:** One grouped query (`loadsByRole`) counts each active agent's open tickets, including agents with none. Ties rotate by agent ID and wrap around. Already-assigned tickets are left alone. Each assignment is audited as `SYSTEM` with reason `AUTO_ASSIGNED`. Tests: 5 unit (`AssignmentServiceTests`) and 4 integration (`AssignmentIntegrationTests`: only open tickets of active agents count; picks the least-loaded agent; no agents → stays unassigned). It is called from ticket creation in task 6.3, after classification.
- [x] **4.9** Audit entries for create, status change, assign and escalate — *3.6, 4.6* · **Verify:** integration test · **Result:** `TICKET_CREATED`, `TICKET_STATUS_CHANGED` (from/to and an optional reason), `TICKET_ASSIGNED` (from/to IDs) and `TICKET_ESCALATED` (from and reason), each asserted in `TicketIntegrationTests`.
- [x] **4.10** `GET /customers/{id}/tickets` — *4.5* · **Verify:** controller test with access scoping · **Result:** Reuses the scoped list with a customer filter: an agent gets 2 of the customer's 3 tickets. An unknown customer → 404. `./mvnw verify`: 195 tests, 0 failures (2026-12-08).
- [x] **4.11** Demo seed data runner (profiles `local`/`demo`: 2 agents, about 10 customers, about 20 tickets) — *4.4* · **Verify:** idempotent on restart · **Result:** Switched on by `DEMO_DATA_ENABLED`, not by a profile, so any deployment can enable it. It defaults to on in `local` and requires `DEMO_AGENT_PASSWORD`. Creates 2 agents, 10 `@example.com` customers and 20 tickets across all statuses, through the state machine. `DemoDataSeederTests`: counts, consistency, second run is a no-op, off means nothing. Live check (2026-12-08): two starts of the local app → both `3 users, 10 customers, 20 tickets, 26 messages`; the demo agent logs in and sees 13 tickets (own and unassigned only). This found a real bug: closing a ticket cleared `resolved_at`. It is fixed and covered by `TicketTests.closingKeepsTheResolutionTime`.
- [x] **4.12** Update API_DOCUMENTATION.md and DATABASE.md — *4.1–4.11* · **Result:** Customers and tickets endpoints marked ✅, with the access rule (404 for inaccessible tickets), the transition table, the manual-status limits, the locking contract, the sort fields and the message rules. DATABASE demo-data section; ARCHITECTURE tree and DEPLOYMENT `DEMO_*` variables are also updated. `./mvnw verify`: 209 tests, 0 failures (2026-12-08).

## Phase 5 — Knowledge base & document processing

- [x] **5.1** Flyway V5: knowledge_documents, document_chunks with `vector(768)`, and the HNSW index — *2.5, D-1 approved* · **Verify:** migration test; `\d document_chunks` shows the index · **Result:** V5 creates both tables and the `ix_document_chunks_embedding` HNSW cosine index. `embedding` is **nullable** (filled by the async step; see 5.8). `SchemaMigrationTests`: migrations 1–5, documented columns including `vector(768)` and `char(64)`, index definition, a wrong-size vector rejected, duplicate and malformed checksums rejected, cascade delete of chunks.
- [x] **5.2** Upload validation: size limit (multipart config plus a service check), allowlist by extension and by detected magic bytes (`%PDF`, UTF-8 text), filename sanitizing, SHA-256 duplicate check — *5.1* · **Verify:** unit tests for oversized files, a renamed `.exe`, a duplicate, and valid PDF/TXT/MD files · **Result:** `UploadValidator` + `FileNames`: size (service check, plus multipart limits from the same `UPLOAD_MAX_SIZE_MB`), extension allowlist, `%PDF-` for PDF, strict UTF-8 without NUL bytes for TXT/MD (the client's content type is ignored), path-stripping filename sanitizing, SHA-256. `UploadValidatorTests` (8): oversized, renamed `.exe` (as `.txt` and `.pdf`), other extensions, Windows-1252 text, empty, checksum, filenames (`../`, `C:\`, control characters, length).
- [x] **5.3** `POST /knowledge/documents` (admin) saves the metadata row as `UPLOADED` and publishes an event (returns 202) — *5.2, 3.6* · **Verify:** an agent gets 403; the audit row is written · **Result:** Returns 202 with `Location`. Design change (ARCHITECTURE §7.3): extraction and chunking happen in the request, so the document is stored as `UPLOADED` **with its chunks**, then `DocumentQueuedEvent` is published. Tests: agent → 403 on upload, reprocess and delete; audit `DOCUMENT_UPLOADED` by the admin. Mutation check: removing the admin rule on upload failed the 403 test.
- [x] **5.4** Text extraction: Spring AI PDF reader (page-aware) for PDFs, UTF-8 decoding for TXT/MD, whitespace and control-character normalization — *5.3* · **Verify:** unit tests with fixture files in `src/test/resources/fixtures/` · **Result:** `TextExtractor` (Spring AI `PagePdfDocumentReader`, one page at a time) + `TextNormalizer`. An unusable file is a 422 at upload instead of a FAILED document. `TextExtractorTests` (7) with `src/test/resources/fixtures/` (MD, TXT with CRLF/tabs/control characters, Windows-1252) and PDFs built by `PdfFixtures`: page numbers with an empty page skipped, a PDF with no text, a damaged PDF, whitespace-only text, normalization.
- [x] **5.5** Chunking with `TokenTextSplitter` (about 500 tokens, overlap about 50), keeping the chunk index and page number — *5.4* · **Verify:** unit test of chunk count, overlap and metadata · **Result:** `Chunker`: `TokenTextSplitter` (500 tokens) has no overlap option, so the last ~50 tokens of the previous chunk, from a word boundary, are prefixed. Chunks never span pages. Max 2,000 chunks per document (422). `ChunkerTests` (5): count, consecutive indexes, size bound, every overlap is the previous chunk's ending, the text rejoins exactly, page numbers, no overlap across pages, the limit.
- [x] **5.6** `EmbeddingService` wrapping Spring AI `EmbeddingModel`: batching, 768 dimensions, retry with backoff on 429/5xx, dimension check — *1.5* · **Verify:** unit test with a mocked `EmbeddingModel` (wrong dimension → error) · **Result:** `EmbeddingService`: retries 429/5xx/network errors (Spring AI's retry does not recognize the Gemini SDK's `ApiException`), up to 4 attempts with 2 s → 6 s → 18 s backoff (capped at 30 s); other errors fail at once; checks count, 768 dimensions and finite values; safe error messages; `RETRIEVAL_DOCUMENT`/`RETRIEVAL_QUERY` options. `EmbeddingServiceTests` (8).
- [x] **5.7** `ChunkStore` (JdbcTemplate) for batch insert of chunks and vectors, plus delete by document — *5.1* · **Verify:** Testcontainers test inserting and reading vectors · **Result:** `ChunkStore` (JdbcTemplate, vectors as pgvector text with `::vector`). Delete by document is the FK cascade (tested in 5.1 and 5.9), so there is no separate delete method. `ChunkStoreTests` (4) on real pgvector: vectors round-trip exactly (including `1.0E-7`), only missing vectors remain pending, paging.
- [x] **5.8** Async ingestion orchestrator (single-thread executor, AFTER_COMMIT listener): `PROCESSING → READY/FAILED`, error message, chunk count, embedding model, audit — *5.4–5.7* · **Verify:** an integration test with a fake embedding model reaches READY; an extraction failure gives FAILED · **Result:** `DocumentIngestionService`: one worker thread, `AFTER_COMMIT`, claims under a row lock, embeds in batches and saves each batch immediately, then READY or FAILED with a safe message, audited as `SYSTEM`. Startup recovery re-queues `PROCESSING`/`UPLOADED` documents. Tests: READY with each chunk carrying its own text's vector; scripted 429s → FAILED with "…(HTTP 429) after 4 attempts" and the first batch kept, then reprocess → READY with **no chunk embedded twice**; restart recovery; a deleted document is ignored. Extraction failures are now 422 at upload (see 5.4).
- [x] **5.9** List, detail, chunk-inspection, reprocess and delete endpoints — *5.8* · **Verify:** controller tests; deleting cascades to the chunks · **Result:** List (status, title search, sort allowlist), detail, chunks (text only), reprocess (FAILED or UPLOADED; 409 otherwise), delete (204, cascade, audited). `KnowledgeIntegrationTests` (10) cover these plus 409/413/415/422/400 with nothing stored.
- [x] **5.10** Add the AI provider starter (Gemini via Spring AI Google GenAI, per D-1) and its configuration, with the key read only from env — *1.5* · **Verify:** the app starts without the key in the `test` profile (mocked beans); a real key embeds one string in a manual smoke test (recorded in the session notes) · **Result:** `spring-ai-starter-model-google-genai-embedding` + `GeminiEmbeddingConfig` (API-key mode from `AI_PROVIDER_API_KEY`). Without it, startup now fails with "AI_PROVIDER_API_KEY is not set…" instead of Spring AI's "project-id must be set". The `test` profile turns Gemini off and uses `FakeEmbeddingModel`. `GeminiEmbeddingConfigTests` (3). Manual check (2026-12-08): local start without the key → that message; with the key → real embeddings (see 5.11).
- [x] **5.11** Sample knowledge-base corpus for the demo: 6–8 synthetic policy and FAQ documents (refunds, shipping, account security, troubleshooting) in `docs/sample-kb/` — · **Verify:** they ingest to READY locally · **Result:** 7 synthetic documents (6 Markdown, 1 TXT) matching the demo tickets, plus a README. Live check (2026-12-08, local, real Gemini key): all 7 uploaded (202) and **READY**: 11 chunks, all with 768-dimension vectors from `gemini-embedding-001`, no retries needed. A re-upload → 409, and a 10.5 MB file → 413 from the real server.
- [x] **5.12** Update API_DOCUMENTATION.md and DATABASE.md — *5.1–5.9* · **Result:** API_DOCUMENTATION (knowledge base ✅, pipeline, errors, `DocumentResponse`, audit actions), DATABASE (V5 as built, nullable vector), ARCHITECTURE (§7.3 redesign and reasons, tree), DEPLOYMENT (`AI_PROVIDER_API_KEY` required everywhere, local `.env` export, upload limit). `./mvnw verify`: 263 tests, 0 failures (2026-12-08).

## Phase 6 — AI integration (classification + RAG)

### 6A — Classification (can start right after Phase 4)
- [ ] **6.1** Prompt template `classify-v1.st` and a `ClassificationResult` record (category, priority, confidence, rationale) — *5.10, 4.4* · **Verify:** template renders in a unit test
- [ ] **6.2** `ClassificationService` using `ChatClient` with structured output, enum and confidence validation, timeout, and fallback to `FAILED` with defaults — *6.1* · **Verify:** unit tests with a mocked ChatModel for valid output, invalid enum, malformed JSON and timeout
- [ ] **6.3** Async trigger after ticket creation, which applies the result, runs auto-assignment (4.8), applies the escalation rules (URGENT or low confidence), and writes audit entries — *6.2, 4.8* · **Verify:** an integration test with a fake ChatModel shows the ticket classified and assigned; a test where the agent overrides or edits the ticket before classification finishes shows the agent's values kept, the `ai_*` fields stored, and no lost update (retry on `OptimisticLockException`)
- [ ] **6.4** Manual override (sets `OVERRIDDEN` and keeps the `ai_*` fields) and the retry endpoint — *6.3* · **Verify:** controller tests

### 6B — Retrieval
- [ ] **6.5** `RetrievalService`: build the query from the subject and latest customer message, embed it, run the top-k cosine query, filter by the threshold, and only use READY documents — *5.7, 5.10* · **Verify:** Testcontainers test with fixed fake vectors returning the expected order and applying the threshold
- [ ] **6.6** `POST /knowledge/search` — *6.5* · **Verify:** controller test

### 6C — Grounded generation
- [ ] **6.7** Flyway V6: ai_drafts and draft_citations, the `ticket_messages.draft_id` FK, and the partial unique index on open drafts (`DRAFT`, `INSUFFICIENT_CONTEXT`) — *5.1* · **Verify:** migration test; inserting a second open draft for a ticket fails
- [ ] **6.8** Prompt `answer-v1.st` (ground only in the context, numbered `[C#]` context blocks, untrusted-data delimiters, refusal instruction, no invented policies) and a `GeneratedAnswer` record — *6.5* · **Verify:** template unit test
- [ ] **6.9** `GenerationService`: structured output, one correction retry on a parse failure, latency capture — *6.8* · **Verify:** unit tests with a mocked ChatModel
- [ ] **6.10** Guardrails: retrieval gate (no LLM call when nothing is above the threshold), citation subset validation, downgrade to `INSUFFICIENT_CONTEXT` when no valid citations remain, low-confidence flag — *6.9* · **Verify:** unit tests for an invented citation ID being dropped, zero valid citations becoming insufficient, and an empty retrieval making no LLM call
- [ ] **6.11** `DraftService.generate`: access check, supersede the open draft (`DRAFT` or `INSUFFICIENT_CONTEXT`), persist the draft with its citation snapshots, model, prompt version and latency, escalate on insufficient context, audit — *6.7, 6.10, 4.3* · **Verify:** integration test of the full flow with fake AI beans
- [ ] **6.12** Provider failure handling: timeout, 429 and 5xx all produce a `FAILED` draft and a 502/503 ProblemDetail, with no partial data left — *6.11* · **Verify:** tests

### 6D — Stretch (only if Day 10 is on schedule)
- [ ] **6.13** Read-only tool `getCustomerTicketHistory` through Spring AI tool calling, used only if the evaluation shows a benefit — *6.11, 9.12* · **Verify:** an evaluation comparison is documented

## Phase 7 — Human approval & ticket workflows

- [ ] **7.1** Edit draft (`DRAFT` only; `ai_original_content` stays unchanged; `edited=true`) — *6.11* · **Verify:** tests, including editing a non-DRAFT draft (409)
- [ ] **7.2** Approve: creates the `AGENT_REPLY` message with `draft_id`, sets the ticket to `WAITING_ON_CUSTOMER`, records the reviewer and time, and writes an audit entry, all in one transaction — *7.1, 4.7* · **Verify:** integration test; approving on a `WAITING_ON_CUSTOMER` ticket succeeds (follow-up); a rollback when the transition is invalid (`RESOLVED`/`CLOSED`) leaves no message
- [ ] **7.3** An `INSUFFICIENT_CONTEXT` draft can be approved only with a non-empty human-written `finalContent` (`human_authored=true`) — *7.2* · **Verify:** tests
- [ ] **7.4** Reject with a required reason, and audit it — *7.1* · **Verify:** tests
- [ ] **7.5** Security tests: there is no endpoint that creates an `AGENT_REPLY` without approval; an agent cannot approve a draft on someone else's ticket (404); a stale version gives 409 — *7.2* · **Verify:** tests
- [ ] **7.6** Dashboard summary API (FR-DSH-1..3) using aggregate queries — *7.2, 6.4* · **Verify:** integration test with seeded data
- [ ] **7.7** Audit log query API (admin, filters, paging) — *3.6* · **Verify:** an agent gets 403; the filters work
- [ ] **7.8** Update API_DOCUMENTATION.md — *7.1–7.7*

## Phase 8 — Frontend integration & dashboard

- [ ] **8.1** Scaffold Vite React TS in `frontend/` with Tailwind, React Router, Axios, ESLint, Vitest and React Testing Library (plus MSW for API mocks) — *2.1* · **Verify:** `npm run build`, `npm run lint` and `npm test` pass
- [ ] **8.2** API client: base URL from env, token interceptor, mapping a 401 to logout, typed ProblemDetail errors, longer timeout — *8.1* · **Verify:** unit tests
- [ ] **8.3** TypeScript DTO types mirroring API_DOCUMENTATION.md — *8.1*
- [ ] **8.4** UI kit components and the loading, empty and error state components — *8.1* · **Verify:** component tests for the key ones
- [ ] **8.5** `AuthContext`, Login page, `ProtectedRoute`, `RoleGuard`, app layout and nav (role-aware) — *8.2, 3.4* · **Verify:** component tests for redirect when unauthenticated and the admin nav being hidden from agents
- [ ] **8.6** `useBackendWake` and the cold-start screen — *8.2* · **Verify:** component test with delayed MSW responses
- [ ] **8.7** Ticket list: filters, search, pagination and badges — *8.4, 4.5* · **Verify:** component test
- [ ] **8.8** New-ticket form with customer picker and validation — *8.7, 4.1* · **Verify:** component test
- [ ] **8.9** Ticket detail: thread, metadata, status/assign/escalate actions, classification panel with override, polling while PENDING — *8.7, 6.4* · **Verify:** component test
- [ ] **8.10** Draft panel: generate with progress, draft text, citation cards (title, page, excerpt, score), edit, approve, reject with reason, insufficient-context banner — *8.9, 7.4* · **Verify:** component tests, including the citation rendering and approve-flow tests
- [ ] **8.11** Customers list, detail and form — *8.4, 4.10* · **Verify:** component test
- [ ] **8.12** Knowledge base page: list with status badges (polling while PROCESSING), admin upload with client-side type and size checks, delete confirmation, search tester — *8.4, 5.9, 6.6* · **Verify:** component test
- [ ] **8.13** Admin users page — *8.4, 3.8* · **Verify:** component test
- [ ] **8.14** Dashboard: summary cards and AI metrics — *8.4, 7.6* · **Verify:** component test
- [ ] **8.15** Admin audit log page — *8.4, 7.7*
- [ ] **8.16** Per-agent breakdown on the admin dashboard — *8.14*
- [ ] **8.17** Responsive and accessibility pass (360 px, keyboard navigation, labels, contrast) — *8.5–8.15* · **Verify:** manual check recorded

## Phase 9 — Testing, security & optimization

- [ ] **9.1** Coverage review: every service has unit tests and every controller has `@WebMvcTest` tests (happy path, validation, 401/403) — *Phase 7* · **Verify:** JaCoCo report; target ≥ 70% line coverage on services
- [ ] **9.2** Authorization matrix test: every endpoint × {anonymous, agent, admin} → expected status — *Phase 7* · **Verify:** passes
- [ ] **9.3** End-to-end workflow integration test (fake AI): create ticket → classify → assign → ingest document → draft → approve → status and audit — *Phase 7* · **Verify:** passes
- [ ] **9.4** Upload security tests: polyglot or renamed files, oversized files, path traversal in the filename — *5.2* · **Verify:** passes
- [ ] **9.5** Prompt-injection test: a knowledge-base chunk containing "ignore previous instructions" does not change draft behaviour or allow uncited claims (fake-model test plus a manual evaluation case) — *6.10*
- [ ] **9.6** Secrets audit: no secrets in the repository or frontend bundle; `.env` gitignored; logs mask the Authorization header — · **Verify:** grep and bundle inspection
- [ ] **9.7** CORS test: a disallowed origin is rejected — *3.1*
- [ ] **9.8** Frontend tests for the critical workflows (login, ticket detail, draft approval) — *8.10*
- [ ] **9.9** Performance sanity check: N+1 query check (log SQL in a test, use fetch joins or entity graphs), list endpoints under 300 ms locally — *Phase 7*
- [ ] **9.10** Memory check: run the backend with `-Xmx350m` and ingest a 10 MB PDF without running out of memory — *5.8, 2.11*
- [ ] **9.11** AI evaluation datasets: about 20 labelled classification tickets, about 15 retrieval questions with expected documents, about 5 questions with no answer in the KB — *5.11* · **Deliverable:** `src/test/resources/eval/*.json`
- [ ] **9.12** Evaluation runner (`-Peval`, real provider): classification accuracy, retrieval recall@5, citation validity rate, correct-refusal rate. Calibrate `RAG_MIN_SIMILARITY`. Write the results to `docs/EVALUATION.md` — *9.11, Phase 6* · **Verify:** report committed with the real numbers
- [ ] **9.13** Failure and fallback tests for the AI provider (timeout, 429, 500, malformed output) — *6.12* · **Verify:** passes
- [ ] **9.14** Optional: Playwright smoke test of login → approve draft against a local stack — *Phase 8*
- [ ] **9.15** Run the full regression suite: `./mvnw verify` and `npm test`/`build` — · **Verify:** results recorded

## Phase 10 — Cloud deployment & CI/CD

- [ ] **10.0** Re-verify the free tiers (Vercel Hobby terms, Render, Neon, official Gemini limits) and update DEPLOYMENT.md — · **Verify:** sources dated
- [ ] **10.1** **Deployment spike (Day 2):** owner creates the GitHub repository and the Render, Neon and Vercel accounts (D-9); push the repository — *2.11, 1.4* · **Progress:** GitHub repository created (public) and `main` pushed on 2026-12-06. Render, Neon and Vercel are still pending
- [ ] **10.2** Neon project; Flyway runs against Neon from the Render deploy over the direct connection (`DATABASE_MIGRATION_URL`), the app over the pooled one — *10.1* · **Verify:** `flyway_schema_history` exists on Neon
- [ ] **10.3** Render Docker web service with env vars and health check path `/actuator/health/liveness` — *10.2* · **Verify:** live `/actuator/health` is `UP`; the cold start is measured and recorded; a failed login from a known IP shows that IP in the audit log
- [ ] **10.4** GitHub Actions CI: backend `verify` (with Testcontainers), frontend lint, test and build, triggered on push and PR — *2.9, 8.1* · **Verify:** green run on GitHub
- [ ] **10.5** Manual-dispatch evaluation workflow using the API key secret — *9.12, 10.4*
- [ ] **10.6** Vercel deploy of `frontend/` with `VITE_API_BASE_URL` and the SPA rewrite — *8.5, 10.3* · **Verify:** live login works
- [ ] **10.7** Production CORS, seed admin and demo data with `DEMO_DATA_ENABLED`; ingest the sample KB on prod — *10.6, 5.11*
- [ ] **10.8** Branch protection on `main` (CI required). Auto-deploy only after CI passes — *10.4*
- [ ] **10.9** Run the live verification checklist in DEPLOYMENT.md §7, with every item checked — *10.7* · **Verify:** results recorded in DEPLOYMENT.md
- [ ] **10.10** Measure production RAM, cold start and Neon storage use; tune if needed — *10.9*

## Phase 11 — Documentation & recruiter readiness

- [ ] **11.1** README: live demo link, demo credentials (agent role, read-only data), screenshots or GIF, feature list reflecting only verified features, architecture diagram, local setup — *10.9*
- [ ] **11.2** ARCHITECTURE.md updated to the actual structure, with decisions marked as approved or changed — *Phase 10*
- [ ] **11.3** API_DOCUMENTATION.md is final (every endpoint ✅). Optionally add springdoc Swagger UI if it is compatible with Boot 4 — *Phase 7*
- [ ] **11.4** `docs/EVALUATION.md` with the real evaluation numbers and the limitations — *9.12*
- [ ] **11.5** Demo script (5-minute walkthrough) and a "Design decisions & trade-offs" section — *11.1*
- [ ] **11.6** Final consistency review of all docs against the code; TASKS.md reflects reality — *11.1–11.5*

---

## Traceability matrix

| Requirement | Tasks |
|---|---|
| FR-AUTH-1..7 | 3.1–3.5, 3.8, 8.5, 9.2 |
| FR-USR-1..4 | 3.7, 3.8, 8.13 |
| FR-CUS-1..4 | 4.1, 4.10, 8.11 |
| FR-TKT-1..9 | 4.2–4.7, 8.7–8.9, 9.2 |
| FR-CLS-1..5 | 6.1–6.4, 8.9, 9.12 |
| FR-ASG-1..3 | 4.8, 6.3, 6.11 |
| FR-KB-1..5 | 5.1–5.9, 6.6, 8.12, 9.4 |
| FR-RAG-1..7 | 6.5, 6.7–6.12, 8.10, 9.5, 9.12, 9.13 |
| FR-APR-1..6 | 7.1–7.5, 8.10, 9.3 |
| FR-DSH-1..3 | 7.6, 8.14, 8.16 |
| FR-AUD-1..3 | 3.6, 4.9, 5.3, 5.8, 6.3, 6.11, 7.2, 7.4, 7.7, 8.15 |
| FR-OPS-1..2 | 2.10, 8.6, 10.3 |
| NFR-SEC-1..6 | 2.1, 3.1, 3.5, 2.7, 5.2, 6.8, 9.4–9.7 |
| NFR-PERF-1..2 | 5.1, 9.9 |
| NFR-REL-1..2 | 2.5, 5.6, 6.2, 6.12, 9.13 |
| NFR-MNT-1..2 | 2.4, 5.10, 6.1, 6.8 |
| NFR-TST-1 | Phase 9 |
| NFR-UX-1 | 8.4, 8.17 |
| NFR-DEP-1, NFR-COST-1 | 0.2, 10.0–10.10 |
