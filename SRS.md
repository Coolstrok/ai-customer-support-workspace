# Software Requirements Specification — AI Customer-Support Workspace

| Field | Value |
|---|---|
| Version | 0.1 (draft, pending owner approval) |
| Date | 2026-11-23 |
| Source of truth for instructions | [CLAUDE.md](CLAUDE.md) |
| Implementation plan | [TASKS.md](TASKS.md) |

---

## 1. Purpose

A web application for support teams. It holds customer tickets and uses AI for three jobs: classifying tickets, finding relevant knowledge-base content, and drafting replies grounded in that content with citations. A human agent must approve every reply before the customer receives it.

## 2. Scope

### 2.1 In scope (MVP)

- Staff authentication (JWT) with two roles: `ADMIN`, `SUPPORT_AGENT`.
- Management of users, customers and tickets.
- AI classification of each ticket's category and priority, with a manual override.
- Rule-based ticket assignment and escalation.
- Knowledge-base document upload (PDF, TXT, Markdown), parsing, chunking, embedding and storage in pgvector.
- Semantic retrieval and AI-drafted replies with verifiable source citations.
- A detection path for insufficient context that escalates the ticket instead of producing an answer.
- Approval of drafts by a human: edit, approve or reject.
- Audit logging of security-relevant and workflow-relevant actions.
- A dashboard with operational summary metrics.
- Free-tier public deployment with CI.

### 2.2 Out of scope for the MVP (deferred, see §8)

Real email delivery, a customer self-service portal, refresh tokens and password reset, OCR, DOCX ingestion, SLA timers, real-time updates, multi-tenancy, autonomous agents, and advanced analytics charts.

## 3. Actors and roles

| Actor | Description | Capabilities |
|---|---|---|
| `ADMIN` | Support team lead or operator | Everything a `SUPPORT_AGENT` can do, plus: manage users, manage knowledge-base documents, view all tickets, reassign any ticket, view audit logs, see dashboard metrics for the whole team |
| `SUPPORT_AGENT` | Front-line agent | Manage customers. Create tickets. View and work on tickets assigned to them and on the unassigned queue. Request AI drafts; edit, approve and reject drafts on tickets they can access. Search the knowledge base (read-only) |
| Customer | End customer (no login) | Represented as a `Customer` record. Their messages are entered by agents (see decision D-4) |
| AI subsystem | Internal service | Classifies tickets and generates **drafts only**. It never changes ticket ownership on its own authority and never sends messages |

## 4. Functional requirements

Each requirement has an ID. The traceability matrix in [TASKS.md](TASKS.md#traceability-matrix) maps each one to tasks.

### 4.1 Authentication & authorization (AUTH)

| ID | Requirement |
|---|---|
| FR-AUTH-1 | Users sign in with email and password and receive a signed JWT access token (default lifetime 60 min, configurable). |
| FR-AUTH-2 | Passwords are stored with BCrypt (cost ≥ 10). Plaintext passwords are never logged or returned. |
| FR-AUTH-3 | Every API endpoint except login and health requires a valid token. |
| FR-AUTH-4 | Authorization is enforced on the backend with role checks and resource-level checks (ticket access rules in FR-TKT-9). |
| FR-AUTH-5 | Deactivated users cannot sign in, and their existing tokens are rejected. |
| FR-AUTH-6 | `GET /auth/me` returns the current user's profile and role. |
| FR-AUTH-7 | Failed logins return a generic error that does not reveal whether the email exists. |

### 4.2 User management (USR) — ADMIN only

| ID | Requirement |
|---|---|
| FR-USR-1 | An admin can create users with a name, email, role and initial password. |
| FR-USR-2 | An admin can list users with pagination. |
| FR-USR-3 | An admin can change a user's role and activate or deactivate the user. An admin cannot deactivate themselves. |
| FR-USR-4 | On first startup, a seed admin is created from environment variables if no admin exists. |

### 4.3 Customer management (CUS)

| ID | Requirement |
|---|---|
| FR-CUS-1 | Agents and admins can create, view, update and list customers (name, email, company, phone). |
| FR-CUS-2 | Customer email is unique. |
| FR-CUS-3 | The customer list supports search by name, email or company, with pagination. |
| FR-CUS-4 | The customer detail view shows the customer's tickets. |

### 4.4 Ticket management (TKT)

| ID | Requirement |
|---|---|
| FR-TKT-1 | An agent creates a ticket for a customer with a subject and the customer's initial message. |
| FR-TKT-2 | Ticket statuses are `OPEN`, `IN_PROGRESS`, `WAITING_ON_CUSTOMER`, `ESCALATED`, `RESOLVED` and `CLOSED`. The only allowed transitions are those in [ARCHITECTURE.md §7.1](ARCHITECTURE.md#71-ticket-state-machine). |
| FR-TKT-3 | Priorities are `LOW`, `MEDIUM`, `HIGH` and `URGENT`. Categories are `BILLING`, `TECHNICAL`, `ACCOUNT`, `SHIPPING`, `PRODUCT`, `GENERAL` and `OTHER`. |
| FR-TKT-4 | Each ticket has a message thread. Message types are `CUSTOMER` (customer messages entered by an agent), `AGENT_REPLY` (approved outbound reply) and `INTERNAL_NOTE`. |
| FR-TKT-5 | The ticket list supports filters (status, priority, category, assignee, free text), sorting and pagination. |
| FR-TKT-6 | Tickets can be assigned and reassigned. Agents can assign themselves unassigned tickets. Admins can assign any ticket to any active agent. |
| FR-TKT-7 | Tickets can be escalated manually, with a reason. |
| FR-TKT-8 | Concurrent updates are detected through optimistic locking and return `409 Conflict`. |
| FR-TKT-9 | An agent can read and modify only tickets assigned to them or unassigned. Admins can access all tickets (see decision D-3). A ticket the agent cannot access is reported as `404 Not Found`, not `403`, so its existence is not revealed. |

### 4.5 AI classification (CLS)

| ID | Requirement |
|---|---|
| FR-CLS-1 | When a ticket is created, the system classifies it asynchronously into a category and a priority, with a confidence score (0–1) and a short rationale, using structured LLM output. |
| FR-CLS-2 | Classification output is validated against the allowed enums. Invalid output, a timeout or a provider error marks classification `FAILED` and leaves the defaults (`GENERAL`/`MEDIUM`). Ticket creation never fails because the AI did. |
| FR-CLS-3 | An agent can override the category and priority manually. The AI's original suggestion is kept for evaluation. |
| FR-CLS-4 | An agent can re-run classification on demand. |
| FR-CLS-5 | Classification never overwrites an agent's concurrent changes: an earlier manual override wins (the AI suggestion is still stored), and optimistic-lock conflicts are retried. |

### 4.6 Assignment & escalation (ASG)

| ID | Requirement |
|---|---|
| FR-ASG-1 | After classification, a ticket left unassigned is auto-assigned to the active agent with the fewest open tickets (round-robin on ties). |
| FR-ASG-2 | `URGENT` tickets, tickets whose classification confidence is below a configurable threshold (default 0.5), and tickets whose draft has insufficient context are flagged and moved to `ESCALATED` for admin attention. |
| FR-ASG-3 | Auto-assignment and escalation are recorded in the audit log with the reason. |

### 4.7 Knowledge base & ingestion (KB)

| ID | Requirement |
|---|---|
| FR-KB-1 | Admins upload documents with a title. Allowed types are PDF, TXT and MD. The maximum size is 10 MB (configurable). The content type is checked by inspecting the file content as well as the extension. |
| FR-KB-2 | Ingestion runs asynchronously: extract text → split into chunks of about 500 tokens with overlap → embed in batches → store chunks and vectors. Document status goes `UPLOADED → PROCESSING → READY` or `FAILED`, with an error message. |
| FR-KB-3 | Duplicate uploads (same SHA-256 checksum) are rejected with `409`. |
| FR-KB-4 | Everyone can list and view documents. Only admins can upload, delete and re-process. Deleting a document removes its chunks. Existing citations keep a snapshot of the cited text. |
| FR-KB-5 | Authenticated users can run a knowledge-base search that returns the top matching chunks with similarity scores. It is useful for agents and for demos. |

### 4.8 RAG response generation (RAG)

| ID | Requirement |
|---|---|
| FR-RAG-1 | An agent requests an AI draft for a ticket. The system builds a retrieval query from the ticket's subject and latest customer message and retrieves the top-k chunks (default k=5) above a minimum similarity threshold (configurable, calibrated by evaluation). |
| FR-RAG-2 | If no chunk meets the threshold, the system does **not** call the LLM to answer. It creates an `INSUFFICIENT_CONTEXT` draft that says a reliable answer cannot be given, and escalates the ticket. |
| FR-RAG-3 | The LLM is told to answer only from the supplied context, and it returns structured output: answer text, the IDs of the chunks it cited, a confidence score, and an `insufficientContext` flag. |
| FR-RAG-4 | Citations are validated on the server. Only chunk IDs that were actually retrieved are kept. If the model claims an answer with no valid citations, the draft is treated as insufficient context. |
| FR-RAG-5 | Each draft stores its citations with the document title, chunk index, excerpt snapshot and similarity score. The UI shows them next to the draft. |
| FR-RAG-6 | Each draft records the model name, prompt version and latency for traceability. |
| FR-RAG-7 | LLM or embedding failures produce a clear error state on the draft (`FAILED`) and do not corrupt ticket data. The agent can retry. |

### 4.9 Human approval workflow (APR)

| ID | Requirement |
|---|---|
| FR-APR-1 | Draft statuses are `DRAFT`, `APPROVED`, `REJECTED`, `SUPERSEDED`, `INSUFFICIENT_CONTEXT` and `FAILED`. |
| FR-APR-2 | Only a human user with access to the ticket can approve a draft. No code path lets the AI subsystem approve or send. |
| FR-APR-3 | The agent can edit the draft text before approving. The original AI text and the final approved text are both stored. |
| FR-APR-4 | Approval creates an `AGENT_REPLY` message in the ticket thread ("sent"; actual delivery is simulated in the MVP, see decision D-4). The ticket moves to (or stays in) `WAITING_ON_CUSTOMER`, so follow-up replies are allowed. |
| FR-APR-5 | Rejecting requires a reason. A ticket has at most one open draft (`DRAFT` or `INSUFFICIENT_CONTEXT`). Generating a new draft marks the earlier open draft as `SUPERSEDED`. |
| FR-APR-6 | An `INSUFFICIENT_CONTEXT` draft cannot be approved as-is. The agent must write the reply text themselves (an edited reply with no AI citations is allowed and is flagged as human-authored). |

### 4.10 Dashboard (DSH)

| ID | Requirement |
|---|---|
| FR-DSH-1 | Summary: ticket counts by status, priority and category; the number escalated; the open tickets assigned to the current user. |
| FR-DSH-2 | AI metrics: drafts generated, approval rate, edit rate (approved with edits), insufficient-context rate, classification override rate. |
| FR-DSH-3 | Agents see their own figures and the team totals. Admins also see a breakdown by agent. |

### 4.11 Audit logging (AUD)

| ID | Requirement |
|---|---|
| FR-AUD-1 | The following are recorded: login success and failure, user create/role change/deactivate, ticket create/status change/assign/escalate, classification result and override, document upload/delete/ingestion result, draft generate/edit/approve/reject. |
| FR-AUD-2 | Each entry stores the actor (null for system), action, entity type and ID, a JSON details field, and a timestamp. Secrets and passwords are never stored. |
| FR-AUD-3 | Audit entries are append-only (no update or delete API). Admins can list them with filters and pagination. |

### 4.12 Health & operations (OPS)

| ID | Requirement |
|---|---|
| FR-OPS-1 | A public health endpoint reports application status and database status. |
| FR-OPS-2 | The frontend detects a sleeping backend (cold start) and shows a "waking up the server" state instead of an error. |

## 5. Non-functional requirements

| ID | Category | Requirement |
|---|---|---|
| NFR-SEC-1 | Security | All secrets (DB URL, JWT secret, AI API keys, seed admin password) come from environment variables. `.env` files are gitignored, and a `.env.example` is committed. |
| NFR-SEC-2 | Security | CORS only allows the configured frontend origin(s). |
| NFR-SEC-3 | Security | Inputs are validated with Bean Validation. Errors use RFC 9457 Problem Details and never expose stack traces. |
| NFR-SEC-4 | Security | Uploads are restricted by size and by detected content type, and file names are sanitized. Text from uploaded documents is treated as untrusted data in prompts (a prompt-injection boundary). |
| NFR-SEC-5 | Security | Entities are never serialized directly. DTOs exclude sensitive fields such as `passwordHash`. |
| NFR-SEC-6 | Security | Login is rate-limited (simple in-memory limiter per IP and email). |
| NFR-PERF-1 | Performance | Non-AI API calls take under 300 ms p95 with a warm backend. Draft generation should finish in under 15 s and is shown with a progress state. |
| NFR-PERF-2 | Performance | Vector search uses an HNSW index (cosine). |
| NFR-REL-1 | Reliability | AI calls have timeouts and bounded retries with backoff. AI failure never blocks the core ticket workflow. |
| NFR-REL-2 | Reliability | The schema is managed only by Flyway migrations, and the app validates the schema on startup. |
| NFR-MNT-1 | Maintainability | The backend is a modular monolith organized by feature, with layered controller → service → repository code. |
| NFR-MNT-2 | Maintainability | The AI provider can be switched through configuration (Spring AI abstractions). Prompts are versioned templates. |
| NFR-TST-1 | Testing | Service unit tests, controller tests, authorization tests, repository/integration tests (Testcontainers Postgres + pgvector), frontend component tests, and an AI evaluation suite (see TASKS Phase 9). |
| NFR-UX-1 | Usability | Responsive layout (≥ 360 px). Loading, empty, success and error states exist for every data view. |
| NFR-DEP-1 | Deployment | The app runs on free tiers with no payment method if possible. Local development needs no cloud services except the AI API (or a local model). |
| NFR-COST-1 | Cost | No paid plan is enabled without owner approval. |

## 6. Constraints

- The technology stack is fixed by [CLAUDE.md §3](CLAUDE.md).
- The timeline is 2–3 weeks.
- The free tiers impose limits, documented in [DEPLOYMENT.md](DEPLOYMENT.md): a backend instance with 512 MB RAM that sleeps after 15 minutes, and a database limited to 1 GB.

## 7. Assumptions

- Demo data is synthetic. No real customer PII is processed, which matters because free AI tiers may use prompts to improve products.
- One support team (single tenant).
- English-language content.

## 8. Deferred features (post-MVP backlog)

| Feature | Reason for deferral |
|---|---|
| Real email sending / inbound email | Needs a mail provider and domain setup. Simulated delivery shows the same workflow. |
| Customer self-service portal / public ticket form | Adds a third role and anonymous attack surface. |
| Refresh tokens, password reset | Short-lived access tokens are enough for a demo. Password reset needs email. |
| Tool calling (e.g., customer-history lookup) | Phase 3 AI stretch goal. Only added if the core RAG flow is done and tested. |
| OCR, DOCX/HTML ingestion | Extra parsers and memory pressure on a 512 MB instance. |
| SLA timers, business hours, notifications | Not needed to show the core workflow. |
| Real-time updates (WebSocket/SSE) | Polling is enough. Also affects the free tier's sleep behaviour. |
| Charts beyond summary metrics | Low value for the time it would take. |
| Hybrid search (BM25 + vector), re-ranking | Possible optimization once evaluation numbers exist. |

## 9. Architecture decisions

Decisions D-1 to D-9 were approved by the owner on 2026-12-05. They are listed in [ARCHITECTURE.md §12](ARCHITECTURE.md#12-architecture-decisions).
