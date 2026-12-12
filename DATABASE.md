# Database — AI Customer-Support Workspace

> Status: **V1–V6 implemented** (`users`, `customers`, `tickets`, `ticket_messages`, `audit_logs`, `knowledge_documents`, `document_chunks`, `ai_drafts`, `draft_citations`), verified 2026-12-12 by `SchemaMigrationTests` against a fresh Postgres 17 + pgvector container. The Flyway migrations in `backend/src/main/resources/db/migration/` are the source of truth; `SchemaMigrationTests` fails if a column here and in the migrations stop matching, so update both together.

- **Engine:** PostgreSQL 17 with the `vector` extension (pgvector), run through Docker Compose locally and on Neon in production.
- **Connections on Neon:** the app uses the **pooled** connection string; Flyway uses the **direct** (non-pooled) one through `spring.flyway.url`, because the pooler runs in transaction mode and Flyway relies on session-level locks. See [DEPLOYMENT.md §3](DEPLOYMENT.md#3-environment-variables).
- **Conventions:** `snake_case` names. `BIGINT GENERATED ALWAYS AS IDENTITY` primary keys. `TIMESTAMPTZ` timestamps stored in UTC. Enums stored as `VARCHAR` with `CHECK` constraints, which are easier to evolve than Postgres enum types. `created_at` and `updated_at` on mutable tables, with `DEFAULT now()` so plain SQL inserts (seed data, tests) work; JPA auditing sets them in the application. Constraints are named (`uq_*`, `ck_*`, `ix_*`) so errors can be mapped to clear messages.

## 1. Entity-relationship diagram

```mermaid
erDiagram
    users ||--o{ tickets : "assigned_to"
    users ||--o{ tickets : "created_by"
    users ||--o{ ticket_messages : "author"
    users ||--o{ knowledge_documents : "uploaded_by"
    users ||--o{ ai_drafts : "requested_by / reviewed_by"
    users ||--o{ audit_logs : "actor"
    customers ||--o{ tickets : has
    tickets ||--o{ ticket_messages : contains
    tickets ||--o{ ai_drafts : has
    knowledge_documents ||--o{ document_chunks : "split into"
    ai_drafts ||--o{ draft_citations : cites
    document_chunks |o--o{ draft_citations : "source (nullable after delete)"
```

## 2. Tables

### users
| Column | Type | Constraints |
|---|---|---|
| id | BIGINT | PK |
| email | VARCHAR(255) | NOT NULL, UNIQUE, CHECK lower-case (the app normalizes before saving) |
| password_hash | VARCHAR(100) | NOT NULL (BCrypt) |
| full_name | VARCHAR(120) | NOT NULL |
| role | VARCHAR(20) | NOT NULL, CHECK IN ('ADMIN','SUPPORT_AGENT') |
| active | BOOLEAN | NOT NULL DEFAULT TRUE |
| token_version | INT | NOT NULL DEFAULT 0. Incremented to invalidate existing JWTs |
| created_at, updated_at | TIMESTAMPTZ | NOT NULL |

### customers
| Column | Type | Constraints |
|---|---|---|
| id | BIGINT | PK |
| name | VARCHAR(120) | NOT NULL |
| email | VARCHAR(255) | NOT NULL, UNIQUE, CHECK lower-case (so `Dana@x.com` and `dana@x.com` can't be two customers) |
| company | VARCHAR(120) | NULL |
| phone | VARCHAR(40) | NULL |
| created_at, updated_at | TIMESTAMPTZ | NOT NULL |

Index: `lower(name)` and `lower(company)` for search. The `email` column is covered by its unique index.

### tickets
| Column | Type | Constraints |
|---|---|---|
| id | BIGINT | PK |
| customer_id | BIGINT | NOT NULL, FK → customers |
| subject | VARCHAR(200) | NOT NULL |
| status | VARCHAR(30) | NOT NULL DEFAULT 'OPEN', CHECK (OPEN, IN_PROGRESS, WAITING_ON_CUSTOMER, ESCALATED, RESOLVED, CLOSED) |
| priority | VARCHAR(10) | NOT NULL DEFAULT 'MEDIUM', CHECK (LOW, MEDIUM, HIGH, URGENT) |
| category | VARCHAR(20) | NOT NULL DEFAULT 'GENERAL', CHECK (BILLING, TECHNICAL, ACCOUNT, SHIPPING, PRODUCT, GENERAL, OTHER) |
| assigned_to_id | BIGINT | NULL, FK → users |
| created_by_id | BIGINT | NOT NULL, FK → users |
| classification_status | VARCHAR(20) | NOT NULL DEFAULT 'PENDING', CHECK (PENDING, COMPLETED, FAILED, OVERRIDDEN) |
| ai_category | VARCHAR(20) | NULL. The original AI suggestion |
| ai_priority | VARCHAR(10) | NULL |
| ai_confidence | NUMERIC(4,3) | NULL, 0–1 |
| ai_rationale | VARCHAR(500) | NULL |
| classification_prompt_version | VARCHAR(30) | NULL |
| escalation_reason | VARCHAR(300) | NULL |
| version | BIGINT | NOT NULL DEFAULT 0. JPA `@Version` for optimistic locking |
| created_at, updated_at | TIMESTAMPTZ | NOT NULL |
| resolved_at | TIMESTAMPTZ | NULL |

Indexes: `(status)`, `(assigned_to_id, status)`, `(customer_id)`, `(created_at DESC)`.

### ticket_messages
| Column | Type | Constraints |
|---|---|---|
| id | BIGINT | PK |
| ticket_id | BIGINT | NOT NULL, FK → tickets ON DELETE CASCADE |
| type | VARCHAR(20) | NOT NULL, CHECK (CUSTOMER, AGENT_REPLY, INTERNAL_NOTE) |
| author_user_id | BIGINT | NULL, FK → users. NULL means a customer message |
| body | TEXT | NOT NULL, length ≤ 10,000 (enforced in the app) |
| draft_id | BIGINT | NULL, FK → ai_drafts. Set for approved AI-assisted replies |
| created_at | TIMESTAMPTZ | NOT NULL |

Index: `(ticket_id, created_at)`.

### knowledge_documents ✅ (V5)

The uploaded file itself is never stored (decision D-2). Its text is extracted and chunked during the upload request, and only the chunks are kept.

| Column | Type | Constraints |
|---|---|---|
| id | BIGINT | PK |
| title | VARCHAR(200) | NOT NULL |
| original_filename | VARCHAR(255) | NOT NULL (sanitized: last path segment, safe characters only) |
| content_type | VARCHAR(100) | NOT NULL (`application/pdf`, `text/plain` or `text/markdown`, detected from the content) |
| size_bytes | BIGINT | NOT NULL, CHECK > 0 |
| checksum_sha256 | CHAR(64) | NOT NULL, UNIQUE (`uq_knowledge_documents_checksum`), CHECK lowercase hex |
| status | VARCHAR(20) | NOT NULL DEFAULT 'UPLOADED', CHECK (UPLOADED, PROCESSING, READY, FAILED) |
| error_message | VARCHAR(1000) | NULL. Written by our code (e.g. "…rate limit… (HTTP 429) after 4 attempts"), never the provider's raw text |
| chunk_count | INT | NOT NULL DEFAULT 0, CHECK ≥ 0. Set at upload, when the chunks are created |
| embedding_model | VARCHAR(100) | NULL. The model used, needed if re-embedding is ever required |
| uploaded_by_id | BIGINT | NOT NULL, FK → users |
| created_at, updated_at | TIMESTAMPTZ | NOT NULL |

Index: `ix_knowledge_documents_created_at (created_at DESC)` for the default list order.

### document_chunks ✅ (V5)
| Column | Type | Constraints |
|---|---|---|
| id | BIGINT | PK |
| document_id | BIGINT | NOT NULL, FK → knowledge_documents ON DELETE CASCADE |
| chunk_index | INT | NOT NULL. UNIQUE(document_id, chunk_index) (`uq_document_chunks_document_index`), which also serves lookups by document |
| page_number | INT | NULL (PDFs only), CHECK > 0. A chunk never spans two pages |
| content | TEXT | NOT NULL |
| token_count | INT | NOT NULL, CHECK > 0 (cl100k estimate) |
| embedding | vector(768) | **NULL until embedded.** The async step fills it batch by batch, so a reprocess resumes where it stopped. A READY document has a vector on every chunk |
| created_at | TIMESTAMPTZ | NOT NULL |

Index: `ix_document_chunks_embedding USING hnsw (embedding vector_cosine_ops)`. Rows with a NULL embedding are not indexed.

The table is accessed with plain SQL (`ChunkStore`, JdbcTemplate), not JPA: vectors are sent in pgvector's text form with a `::vector` cast (decision D-6).

Retrieval query (`ChunkStore.findNearest`, Phase 6 ✅; it also skips rows without a vector and breaks ties by `c.id`):

```sql
SELECT c.id, c.document_id, d.title, c.chunk_index, c.page_number, c.content,
       1 - (c.embedding <=> :query_vec) AS similarity
FROM document_chunks c
JOIN knowledge_documents d ON d.id = c.document_id AND d.status = 'READY'
ORDER BY c.embedding <=> :query_vec
LIMIT :k;
```

The similarity threshold is applied in Java after the query, so that the HNSW index is still used.

### ai_drafts
| Column | Type | Constraints |
|---|---|---|
| id | BIGINT | PK |
| ticket_id | BIGINT | NOT NULL, FK → tickets ON DELETE CASCADE |
| status | VARCHAR(25) | NOT NULL, CHECK (DRAFT, APPROVED, REJECTED, SUPERSEDED, INSUFFICIENT_CONTEXT, FAILED) |
| ai_original_content | TEXT | NULL. Never modified after insert |
| final_content | TEXT | NULL. Edited or approved text |
| edited | BOOLEAN | NOT NULL DEFAULT FALSE |
| human_authored | BOOLEAN | NOT NULL DEFAULT FALSE. True when the reply was written without usable AI content |
| confidence | NUMERIC(4,3) | NULL |
| retrieval_top_similarity | NUMERIC(4,3) | NULL |
| model_name | VARCHAR(100) | NULL |
| prompt_version | VARCHAR(30) | NULL |
| latency_ms | INT | NULL |
| error_message | VARCHAR(1000) | NULL |
| rejection_reason | VARCHAR(500) | NULL |
| requested_by_id | BIGINT | NOT NULL, FK → users |
| reviewed_by_id | BIGINT | NULL, FK → users |
| reviewed_at | TIMESTAMPTZ | NULL |
| version | BIGINT | NOT NULL DEFAULT 0 |
| created_at, updated_at | TIMESTAMPTZ | NOT NULL |

Index: `(ticket_id, created_at DESC)`. Partial unique index: `UNIQUE (ticket_id) WHERE status IN ('DRAFT','INSUFFICIENT_CONTEXT')`, so each ticket has at most one open draft. Both statuses count as open because both can still be approved.

### draft_citations
| Column | Type | Constraints |
|---|---|---|
| id | BIGINT | PK |
| draft_id | BIGINT | NOT NULL, FK → ai_drafts ON DELETE CASCADE |
| chunk_id | BIGINT | NULL, FK → document_chunks ON DELETE SET NULL |
| document_id | BIGINT | NULL (snapshot. Not a FK, so it survives document deletion) |
| document_title | VARCHAR(200) | NOT NULL (snapshot) |
| chunk_index | INT | NOT NULL |
| page_number | INT | NULL |
| excerpt | TEXT | NOT NULL (snapshot of the cited chunk, truncated to about 1,000 characters) |
| similarity | NUMERIC(4,3) | NOT NULL |
| rank | INT | NOT NULL |

Constraints: `uq_draft_citations_rank (draft_id, rank)`, `rank > 0`. Index `ix_draft_citations_chunk` (for ON DELETE SET NULL when chunks are deleted). `ai_drafts` also checks confidence 0–1, similarity −1–1, latency ≥ 0, and that `reviewed_by_id` and `reviewed_at` are set together.

### audit_logs
| Column | Type | Constraints |
|---|---|---|
| id | BIGINT | PK |
| actor_user_id | BIGINT | NULL, FK → users. NULL means SYSTEM or AI |
| actor_type | VARCHAR(10) | NOT NULL, CHECK (USER, SYSTEM, AI) |
| action | VARCHAR(50) | NOT NULL (e.g., `TICKET_CREATED`, `DRAFT_APPROVED`) |
| entity_type | VARCHAR(30) | NOT NULL |
| entity_id | BIGINT | NULL |
| details | JSONB | NULL. Must never contain secrets or passwords |
| ip_address | VARCHAR(45) | NULL |
| created_at | TIMESTAMPTZ | NOT NULL |

Indexes: `(entity_type, entity_id)`, `(actor_user_id)`, `(created_at DESC)`. The application never runs UPDATE or DELETE on this table.

## 3. Planned migration sequence

| File | Contents |
|---|---|
| V1__enable_vector.sql ✅ | `CREATE EXTENSION IF NOT EXISTS vector;` |
| V2__users.sql ✅ | users |
| V3__customers_tickets.sql ✅ | customers, tickets, ticket_messages (draft_id FK added in V6) |
| V4__audit_logs.sql ✅ | audit_logs |
| V5__knowledge.sql ✅ | knowledge_documents, document_chunks (nullable `vector(768)`), HNSW cosine index |
| V6__ai_drafts.sql ✅ | ai_drafts, draft_citations, FK `fk_ticket_messages_draft`, partial unique index `uq_ai_drafts_open_per_ticket` |

Demo seed data is loaded by `demo/DemoDataSeeder`, an idempotent `ApplicationRunner` switched on by `app.demo.enabled` (`DEMO_DATA_ENABLED`; on by default in the `local` profile), not by Flyway. That keeps production migrations free of demo data. It creates 2 agents, 10 customers with `@example.com` addresses and 20 tickets covering every status. Tickets reach their status through the domain state machine, so `resolved_at` and `escalation_reason` are consistent, and they carry `classification_prompt_version = 'demo-seed'`. It runs after the admin seeder and does nothing if the marker agent `alex.agent@demo.local` already exists. Sample knowledge-base documents are in `docs/sample-kb/` and are uploaded through the API like any other document, since embedding them needs the AI provider.

## 4. Storage budget (Neon Free: 1 GB per project)

Estimate per chunk: vector 768 × 4 B ≈ 3 KB, text about 2.5 KB, and an index overhead of about 3–4 KB, so roughly 10 KB in total. **About 20,000 chunks fit in about 200 MB**, which is far more than a demo needs (about 50 documents × 40 chunks = 2,000 chunks). Audit logs and tickets are negligible at demo scale.
