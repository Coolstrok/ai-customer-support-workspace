# API Documentation — AI Customer-Support Workspace

> Status: **partly implemented.** Endpoints marked ✅ are implemented and covered by integration tests (auth, users, customers, tickets, knowledge base); the rest are the planned contract. An OpenAPI/Swagger UI (springdoc) may be added in Phase 11 if it is compatible with Spring Boot 4.

## Conventions

- **Base URL:** `{API_BASE_URL}/api/v1`
- **Auth:** `Authorization: Bearer <JWT>` on every endpoint except `POST /auth/login` and `GET /actuator/health` (including `/actuator/health/liveness`).
- **Content type:** `application/json`, except document upload, which uses `multipart/form-data`.
- **Timestamps:** ISO-8601 UTC (`2026-11-23T10:15:30Z`).
- **Pagination** ✅ (shared mechanism implemented; applies to each list endpoint as it is built): query parameters `page` (0-based), `size` (default 20, max 100) and `sort` (e.g., `createdAt,desc`; repeat `sort` for several fields). Rules:
  - A `size` above 100 is reduced to 100.
  - Each list accepts only its own documented sort fields. Any other field returns 400 with `errors[].field = "sort"`, and the message lists the allowed fields.
  - Without `sort`, the list's default order applies.
  - `id` is always added as a final tiebreaker, so items don't move between pages.

  Responses use this shape:

```json
{ "content": [ ... ], "page": 0, "size": 20, "totalElements": 134, "totalPages": 7 }
```

- **Errors** ✅ (implemented): RFC 9457 Problem Details, content type `application/problem+json`.
  - `type` is omitted. Per RFC 9457 §3.1, that means `about:blank`.
  - `instance` is the request path.
  - Validation errors (400) add an `errors` array, sorted by `field`.
  - `detail` never contains SQL, constraint names, stack traces or framework messages. Unexpected errors return 500 with `"detail": "An unexpected error occurred"`.

```json
{
  "title": "Validation failed",
  "status": 400,
  "detail": "One or more fields are invalid",
  "instance": "/api/v1/tickets",
  "errors": [ { "field": "subject", "message": "must not be blank" } ]
}
```

| Status | Meaning |
|---|---|
| 400 | Validation error or malformed request |
| 401 | Missing, invalid or expired token; bad credentials |
| 403 | Authenticated, but not allowed: missing role (e.g., an agent calling an admin endpoint), or an action not allowed on a ticket the user can see (e.g., an agent assigning a ticket to someone else) |
| 404 | Resource not found. Also returned for tickets an agent can't access, and for their messages and drafts, so their existence isn't leaked |
| 409 | Invalid state transition (e.g., approving on a `RESOLVED` ticket), duplicate (email, checksum), or optimistic-lock conflict |
| 413 | Upload too large |
| 415 | Unsupported file type |
| 429 | Login rate limit exceeded |
| 502/503 | AI provider failure (draft generation) |

**Roles:** **A** = ADMIN, **S** = SUPPORT_AGENT. "S\*" means an agent can use the endpoint only on tickets they can access (assigned to them or unassigned).

---

## Auth

| Method | Path | Roles | Description |
|---|---|---|---|
| POST | `/auth/login` ✅ | public | Exchange email and password for a JWT. 400 for blank fields; 401 `"Invalid email or password"` for every failure (unknown email, wrong password, deactivated account); 429 with `Retry-After` (seconds) after 5 failures in 5 min from the same IP or for the same email |
| GET | `/auth/me` ✅ | A, S | Current user (`UserResponse`) |

Tokens: send `Authorization: Bearer <accessToken>`.
- A missing token gets 401 with `WWW-Authenticate: Bearer`.
- An invalid, expired or revoked token gets 401 with `WWW-Authenticate: Bearer error="invalid_token"`.
- A token stops working as soon as its user is deactivated or changes role. Sign in again to get a new one.

`POST /auth/login`

```json
// request
{ "email": "agent@demo.local", "password": "••••••••" }
// 200
{ "accessToken": "eyJ...", "tokenType": "Bearer", "expiresIn": 3600,
  "user": { "id": 2, "email": "agent@demo.local", "fullName": "Alex Agent", "role": "SUPPORT_AGENT" } }
```

## Users (admin)

| Method | Path | Roles | Description |
|---|---|---|---|
| GET | `/users?page&size&sort&role&active` ✅ | A | List users (`PageResponse<UserResponse>`). Sort fields: `createdAt` (default, desc), `email`, `fullName`, `role` |
| GET | `/users/{id}` ✅ | A | One user. 404 if unknown |
| POST | `/users` ✅ | A | Create user `{ email, fullName, role, password }` → 201 with `Location: /api/v1/users/{id}` |
| PATCH | `/users/{id}` ✅ | A | Update `{ fullName?, role? }` (at least one). A role change revokes the user's tokens. Admins cannot change their own role (409) |
| PATCH | `/users/{id}/status` ✅ | A | `{ active: true \| false }`. Deactivating revokes the user's tokens. Admins cannot deactivate themselves (409) |
| GET | `/users/agents` ✅ | A, S | Active `SUPPORT_AGENT`s for assignment dropdowns, sorted by name: `[{ id, fullName }]` (not paginated) |

`UserResponse`: `{ id, email, fullName, role, active, createdAt }`. It never contains `passwordHash`.

Rules:
- **Create validation:** `email` must be valid and ≤ 255 characters. It is stored in lower case, and surrounding spaces are rejected. `fullName` is 1–120 characters. `role` is `ADMIN` or `SUPPORT_AGENT`. `password` is 12–72 characters (BCrypt's limit).
- **Duplicates:** a duplicate email, compared case-insensitively, gives 409 `"A user with this email already exists"`.
- **Self-protection:** admins cannot change their own role or deactivate themselves (both 409). Together these keep at least one active admin.
- **Agents:** an agent calling any admin-only endpoint gets 403.
- **Audit:** every change is audited (`USER_CREATED`, `USER_UPDATED` with from/to values, `USER_ACTIVATED`, `USER_DEACTIVATED`). Passwords are never stored in the audit log.

## Customers

Customers are the people who raise tickets; they do not log in. Both roles can manage them.

| Method | Path | Roles | Description |
|---|---|---|---|
| GET | `/customers?q&page&size&sort` ✅ | A, S | Search by name, email or company (case-insensitive substring; `%` and `_` are matched literally). Sort fields: `name` (default, asc), `email`, `company`, `createdAt` |
| POST | `/customers` ✅ | A, S | `{ name ≤120, email, company? ≤120, phone? ≤40 }` → 201 with `Location: /api/v1/customers/{id}`. 409 if the email is already used |
| GET | `/customers/{id}` ✅ | A, S | Customer detail. 404 if unknown |
| PUT | `/customers/{id}` ✅ | A, S | Replace the fields above. 409 if the new email belongs to another customer |
| GET | `/customers/{id}/tickets?page&size&sort` ✅ | A, S | That customer's tickets, filtered by the caller's access (same sort fields as `/tickets`) |

## Tickets

**Access (D-3):** an admin sees every ticket; an agent sees unassigned tickets and tickets assigned to them. A ticket the caller cannot access returns **404**, not 403, so its existence is not revealed. S\* below means "an agent, for a ticket they can access".

**Status rules** (state machine; anything else is 409 `"Invalid state transition"`):

| From | Allowed targets |
|---|---|
| OPEN | IN_PROGRESS, ESCALATED, WAITING_ON_CUSTOMER |
| IN_PROGRESS | WAITING_ON_CUSTOMER, ESCALATED, RESOLVED |
| WAITING_ON_CUSTOMER | IN_PROGRESS, RESOLVED (and WAITING_ON_CUSTOMER again after another reply) |
| ESCALATED | IN_PROGRESS, WAITING_ON_CUSTOMER, RESOLVED — **admins only** (403 for agents) |
| RESOLVED | CLOSED, IN_PROGRESS (reopen) |
| CLOSED | — |

Through `PATCH /status` you can set IN_PROGRESS, RESOLVED and CLOSED. ESCALATED needs the escalate action (it records a reason) and WAITING_ON_CUSTOMER is set by approving a reply (Phase 7); both are 400 here. RESOLVED stamps `resolvedAt`; reopening clears it, closing keeps it.

**Optimistic locking:** status and assignment changes carry the `version` the client last saw. If it is stale, the response is 409 `"Concurrent modification"`; reload and retry. Every successful change returns the ticket with its new `version`.

| Method | Path | Roles | Description |
|---|---|---|---|
| GET | `/tickets?status&priority&category&assignee&customerId&q&page&size&sort` ✅ | A, S | List, scoped as above. `assignee` = `me`, `unassigned` or a user ID (anything else is 400). `q` searches the subject and the customer's name and email. Sort fields: `createdAt` (default, desc), `updatedAt`, `subject` |
| POST | `/tickets` ✅ | A, S | Create `{ customerId, subject ≤200, message ≤10000 }` → 201 with `Location`. Stores the first `CUSTOMER` message. Classification starts with status `PENDING` and runs in the background after the response: the ticket then gets the AI category and priority (unless an agent overrode them), is auto-assigned, and is escalated if the priority is URGENT or the confidence is below `CLASSIFICATION_MIN_CONFIDENCE`. If the AI fails, the status becomes `FAILED` and the defaults (GENERAL/MEDIUM) stay. Poll `GET /tickets/{id}` while `PENDING` |
| GET | `/tickets/{id}` ✅ | A, S\* | Detail, including classification fields |
| PATCH | `/tickets/{id}/status` ✅ | A, S\* | `{ status, version }`. See the status rules above |
| PATCH | `/tickets/{id}/assignment` ✅ | A, S\* | `{ assigneeId \| null, version }`. An agent may only assign the ticket to themselves or release their own ticket (403 otherwise). The assignee must be an active user (400 on `assigneeId`) |
| PATCH | `/tickets/{id}/classification` ✅ | A, S\* | Manual override `{ category, priority, version }` → 200 `TicketResponse` with status `OVERRIDDEN`. The `ai_*` values are kept, and a later AI result never replaces the agent's values. 409 for a stale version |
| POST | `/tickets/{id}/classification/retry` ✅ | A, S\* | Re-run AI classification → 202 `TicketResponse` (status `PENDING`, or still `OVERRIDDEN`) |
| POST | `/tickets/{id}/escalate` ✅ | A, S\* | `{ reason ≤300 }`. Allowed from OPEN, IN_PROGRESS and WAITING_ON_CUSTOMER |
| GET | `/tickets/{id}/messages` ✅ | A, S\* | Thread, oldest first |
| POST | `/tickets/{id}/messages` ✅ | A, S\* | `{ type: CUSTOMER \| INTERNAL_NOTE, body ≤10000 }` → 201. `AGENT_REPLY` is 400: replies are created **only** through draft approval. A `CUSTOMER` message on a CLOSED ticket is 409; on a WAITING_ON_CUSTOMER ticket it moves the ticket back to IN_PROGRESS |

Status changes, assignments and escalations are written to the audit log with the old and new values. Classification adds `TICKET_CLASSIFIED` (actor `AI`), `TICKET_CLASSIFICATION_FAILED` (`SYSTEM`), `TICKET_CLASSIFICATION_OVERRIDDEN` and `TICKET_CLASSIFICATION_RETRIED` (the user).

`TicketResponse`:

```json
{
  "id": 42, "subject": "Charged twice for October",
  "status": "IN_PROGRESS", "priority": "HIGH", "category": "BILLING",
  "customer": { "id": 7, "name": "Dana Lee", "email": "dana@example.com" },
  "assignee": { "id": 2, "fullName": "Alex Agent" },
  "classification": {
    "status": "COMPLETED", "aiCategory": "BILLING", "aiPriority": "HIGH",
    "confidence": 0.91, "rationale": "Customer reports duplicate charge", "promptVersion": "classify-v1"
  },
  "escalationReason": null, "resolvedAt": null, "version": 3,
  "createdAt": "2026-11-23T10:15:30Z", "updatedAt": "2026-11-23T10:20:00Z"
}
```

## AI drafts & approval

| Method | Path | Roles | Description |
|---|---|---|---|
| POST | `/tickets/{id}/drafts` ✅ | A, S\* | Generate a draft (synchronous, ≤ 30 s). Retrieves context from the subject plus the latest customer message; the model is called only if a chunk reaches `RAG_MIN_SIMILARITY`. → 201 `DraftResponse` with `Location`, status `DRAFT` or `INSUFFICIENT_CONTEXT` (the ticket is then escalated). Supersedes the ticket's open draft. If retrieval or the model fails, a `FAILED` draft is stored (the open draft is kept) and the answer is **503** (rate limit, timeout, provider unavailable) or **502** (unusable output) with `draftId` in the ProblemDetail. 409 for a `RESOLVED` or `CLOSED` ticket |
| GET | `/tickets/{id}/drafts` ✅ | A, S\* | Draft history for the ticket, newest first, with citations |
| GET | `/drafts/{id}` ✅ | A, S\* | Draft detail with citations. 404 if the caller cannot see the ticket |
| PUT | `/drafts/{id}` | A, S\* | Edit `{ finalContent, version }` (DRAFT only) |
| POST | `/drafts/{id}/approve` | A, S\* | `{ finalContent?, version }` → creates an `AGENT_REPLY` message. The ticket moves to (or stays in) `WAITING_ON_CUSTOMER`. 409 if the ticket is `RESOLVED` or `CLOSED` |
| POST | `/drafts/{id}/reject` | A, S\* | `{ reason, version }` |

`citations` are snapshots: they stay readable after the document is deleted (`chunkId` becomes `null`). The `[n]` markers in the text match `rank`; the server drops any citation of context it did not supply, and an answer left with none becomes `INSUFFICIENT_CONTEXT`. `lowConfidence` is true for a `DRAFT` whose confidence is below `RAG_MIN_ANSWER_CONFIDENCE`. `reviewedBy` and the edit/approve/reject endpoints come in Phase 7.

Audit actions: `DRAFT_GENERATED` (details: status, citation count, superseded draft, dropped citations) and `DRAFT_GENERATION_FAILED` by the user; `TICKET_ESCALATED` by `SYSTEM` for insufficient context.

`DraftResponse`:

```json
{
  "id": 101, "ticketId": 42, "status": "DRAFT",
  "aiOriginalContent": "Hi Dana, I'm sorry about the duplicate charge... [1]",
  "finalContent": null, "edited": false, "humanAuthored": false,
  "confidence": 0.82, "lowConfidence": false, "retrievalTopSimilarity": 0.78,
  "insufficientContext": false,
  "citations": [
    { "rank": 1, "chunkId": 57, "documentId": 3, "documentTitle": "Refund Policy", "chunkIndex": 4,
      "pageNumber": 2, "excerpt": "Duplicate charges are refunded within 5 business days...", "similarity": 0.78 }
  ],
  "modelName": "gemini-…", "promptVersion": "answer-v1", "latencyMs": 3120, "errorMessage": null,
  "requestedBy": { "id": 2, "fullName": "Alex Agent" },
  "version": 0, "createdAt": "2026-11-23T10:25:00Z"
}
```

## Knowledge base

Everyone signed in can read documents and chunks; only admins upload, reprocess and delete (FR-KB-4).

**Upload pipeline.** In the request: validate (size, extension allowlist, content check: `%PDF-` for PDF, strict UTF-8 without NUL bytes for TXT/MD; the client's `Content-Type` is ignored), check the SHA-256 for duplicates, extract the text (PDF page by page), normalize it and split it into chunks of about 500 tokens with about 50 tokens of overlap. A chunk never spans two PDF pages. The document and its chunks are stored, and the response is **202** with status `UPLOADED`. In the background, the chunks are embedded in batches of 50 (Gemini, 768 dimensions, retry with backoff on 429/5xx), and the document becomes `READY`, or `FAILED` with an `errorMessage`. Poll `GET /knowledge/documents/{id}` for the result. The original file is not stored (D-2).

| Method | Path | Roles | Description |
|---|---|---|---|
| POST | `/knowledge/documents` ✅ | A | multipart: `file` (PDF, TXT or MD, ≤ 10 MB by default), `title` (1–200 characters) → 202 with `Location` and a `DocumentResponse`. Errors: 400 empty file or invalid title; 409 duplicate (`"This file has already been uploaded"`); **413** larger than the limit; **415** extension not allowed or content does not match it; **422** no extractable text (e.g. a scanned PDF), a damaged or password-protected PDF, or more than 2,000 chunks |
| GET | `/knowledge/documents?status&q&page&size&sort` ✅ | A, S | List. `q` searches the title. Sort fields: `createdAt` (default, desc), `title`, `status` |
| GET | `/knowledge/documents/{id}` ✅ | A, S | Detail (status, chunk count, error, embedding model). 404 if unknown |
| GET | `/knowledge/documents/{id}/chunks?page&size` ✅ | A, S | Chunks in document order, text only, no vectors: `[{ id, chunkIndex, pageNumber, content, tokenCount }]` |
| POST | `/knowledge/documents/{id}/reprocess` ✅ | A | → 202. Queues a `FAILED` document again (or an `UPLOADED` one that never started). Only chunks still missing a vector are embedded. 409 for `PROCESSING` or `READY` |
| DELETE | `/knowledge/documents/{id}` ✅ | A | 204. Deletes the chunks too (cascade). Allowed in any status. Citation snapshots remain (Phase 7) |
| POST | `/knowledge/search` ✅ | A, S | Search tester: `{ query (1–4000 chars), k? (1–20, default RAG_TOP_K) }` → `{ minSimilarity, results: [{ chunkId, documentId, documentTitle, chunkIndex, pageNumber, excerpt (≤ 400 chars), similarity, relevant }] }`, nearest first, READY documents only. `relevant` means the chunk reaches the threshold and would be given to the model. 503 if the query cannot be embedded |

`DocumentResponse`:

```json
{
  "id": 3, "title": "Refund policy", "originalFilename": "refunds-and-billing.md",
  "contentType": "text/markdown", "sizeBytes": 2441, "status": "READY", "errorMessage": null,
  "chunkCount": 2, "embeddingModel": "gemini-embedding-001",
  "uploadedBy": { "id": 1, "fullName": "Administrator" },
  "createdAt": "2026-12-08T10:15:30Z", "updatedAt": "2026-12-08T10:15:34Z"
}
```

Audit actions: `DOCUMENT_UPLOADED`, `DOCUMENT_REPROCESSED` and `DOCUMENT_DELETED` by the admin; `DOCUMENT_READY` and `DOCUMENT_FAILED` by `SYSTEM`.

## Dashboard

| Method | Path | Roles | Description |
|---|---|---|---|
| GET | `/dashboard/summary` | A, S | Counts by status, priority and category; escalated count; my open tickets; AI metrics (drafts generated, approval rate, edit rate, insufficient-context rate, classification override rate). Admins also get `perAgent[]` |

## Audit logs

| Method | Path | Roles | Description |
|---|---|---|---|
| GET | `/audit-logs?actorId&action&entityType&entityId&from&to&page&size` | A | Read-only list |

## Health

| Method | Path | Roles | Description |
|---|---|---|---|
| GET | `/actuator/health` | public | `{ "status": "UP" }`. Includes the db check (so it wakes Neon). Details are shown only to authenticated admins in prod. Used for the deployment checklist |
| GET | `/actuator/health/liveness` | public | `{ "status": "UP" }`. No db check. Used by Render's health check and the frontend's cold-start detection |
