# Deployment — AI Customer-Support Workspace

> Status: **planned.** Nothing is deployed yet. Per CLAUDE.md §11, nothing will be called "deployed" until the live application has passed the verification checklist in §7.

## 1. Target architecture (free tier)

```
Browser ──► Vercel (static React build)
              │  VITE_API_BASE_URL
              ▼
           Render free web service (Docker, Spring Boot JAR)
              │  JDBC (SSL)                 │  HTTPS
              ▼                             ▼
           Neon Postgres + pgvector      Gemini API (chat + embeddings)
GitHub ──► GitHub Actions CI (build + test) ──► Render/Vercel auto-deploy from main
```

## 2. Provider evaluation (checked 2026-11-23; re-verify before Phase 10)

| Need | Choice | Verified free-tier facts | Limitations and mitigations |
|---|---|---|---|
| Backend | **Render free web service** | Spins down after **15 min** without inbound traffic. Cold start **up to about 1 min**. **750 free instance-hours per workspace per month** (spun-down time doesn't count). Filesystem changes are lost on restart, redeploy or spin-down. ([Render docs](https://render.com/docs/free)) | 512 MB RAM: tune the JVM (`-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -XX:TieredStopAtLevel=1`) and use small thread pools. Java needs a **Docker** deploy. The app is stateless, so the ephemeral disk doesn't matter. The frontend shows a wake-up screen |
| Database | **Neon Free** | 100 projects, **100 CU-hours per project per month**, **1 GB storage per project**, 5 GB egress. Scales to zero after **5 min** idle. **pgvector is included on all plans**. Storage-growing writes fail at the cap, and the Free plan has no overage billing. ([Neon plans](https://neon.com/docs/introduction/plans), [Neon pricing](https://neon.com/pricing)) | Cold start of a few hundred ms (acceptable). Don't run keep-alive pings against the DB: at 0.25 CU, an always-on compute would use 100 CU-hours in about 16 days. Use Neon's **pooled** connection string for the app (Hikari pool of about 5) and the **direct** string for Flyway (`DATABASE_MIGRATION_URL`), since Flyway needs session-level locks that the transaction-mode pooler doesn't keep. Point Render's health check at `/actuator/health/liveness`, which doesn't query the DB, so health checks don't keep Neon awake |
| Frontend | **Vercel Hobby** | Static hosting with automatic deploys from GitHub. *Exact Hobby limits and the non-commercial clause were not re-verified in this pass; check at Phase 10.* | A SPA rewrite to `index.html` is needed for React Router deep links |
| AI | **Google Gemini API free tier** | Rate limits apply per project, and daily quotas reset at midnight Pacific. A Google forum post cites `gemini-embedding-001` free limits of about 100 RPM, 30k TPM and 1k RPD (*unofficial; check in AI Studio*). ([Gemini rate limits](https://ai.google.dev/gemini-api/docs/rate-limits)) | Free-tier data may be used to improve Google products, so use synthetic demo data only. Ingest documents in batches with backoff. Use evaluation runs sparingly |
| CI | **GitHub Actions** | Free for public repositories | Integration tests use Testcontainers, which the Ubuntu runners support |
| File storage | **None in the MVP** (decision D-2) | Supabase Free: about 1 GB file storage, and projects **pause after 7 days of low activity** ([Supabase pausing](https://supabase.com/docs/guides/platform/free-project-pausing)) | Original files are not needed after text extraction. Supabase Storage can be added later behind an adapter |

### Rejected or backup options

- **Koyeb:** the free instance is 512 MB / 0.1 vCPU and scales to zero after 1 h. Several sources report that since **February 2026** (after the Mistral AI acquisition) new users need a credit card (with a pre-authorization hold) or can't get the free plan at all. The official page couldn't be confirmed, so Koyeb is **not chosen** and is only a backup if a card is acceptable. ([Koyeb instances](https://www.koyeb.com/docs/reference/instances))
- **Render free Postgres:** not used. Neon gives more storage and pgvector, and keeping the database separate keeps the architecture portable.
- **Keep-alive pinging of Render:** possible, because 750 h covers one always-on service, but each ping wakes Neon, which would burn CU-hours. The default is **no keep-alive**, with cold starts accepted and explained. If cold starts hurt demos, a ping to `/actuator/health/liveness` (which does not touch the DB) could be considered.

## 3. Environment variables

| Variable | Used by | Example / note |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | backend | `local` / `prod`. The Docker image defaults to `prod` |
| `DATABASE_URL` | backend | `jdbc:postgresql://<host>/<db>?sslmode=require` (Neon pooled host) |
| `DATABASE_MIGRATION_URL` | backend | Neon **direct** (non-pooled) host, used only by Flyway (`spring.flyway.url`). Locally the same as `DATABASE_URL` |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | backend | secret |
| `JWT_SECRET` | backend | Secret. Generate with `openssl rand -base64 32`. Startup fails if it is unset, not base64, or shorter than 32 bytes. The `local` and `test` profiles have non-secret dev defaults |
| `JWT_EXPIRATION_MINUTES` | backend | `60` (default). Must be 1–1440 |
| `CORS_ALLOWED_ORIGINS` | backend | `https://<app>.vercel.app,http://localhost:5173`. Exact origins only: no trailing slash, path or wildcard. Startup fails otherwise. The `local` profile defaults to `http://localhost:5173` |
| `AI_PROVIDER_API_KEY` | backend | Secret: the Gemini API key (D-1). **Required in every profile** (local too); startup fails with `AI_PROVIDER_API_KEY is not set` otherwise. Only the `test` profile runs without it, using a fake embedding model |
| `AI_CHAT_MODEL` | backend | `gemini-3.5-flash-lite` (default). Used for classification and drafts; all prompts request JSON replies |
| `CLASSIFICATION_MIN_CONFIDENCE` | backend | `0.5` (default). A classified ticket below it is escalated (FR-ASG-2) |
| `AI_EMBEDDING_MODEL` | backend | `gemini-embedding-001` |
| `AI_EMBEDDING_DIMENSIONS` | backend | `768` (default). Any other value stops startup, because `document_chunks.embedding` is `vector(768)` |
| `RAG_TOP_K` / `RAG_MIN_SIMILARITY` / `RAG_MIN_ANSWER_CONFIDENCE` | backend | `5` / `0.57` / `0.6` (defaults). `RAG_TOP_K` must be 1–20. The similarity threshold depends on the embedding model. `0.57` comes from a first calibration with `gemini-embedding-001` on the sample KB (2026-12-12): the top match for 6 answerable questions scored 0.592–0.662, and for 5 questions the KB cannot answer 0.436–0.526. Task 9.12 repeats this on a larger set. Below the answer confidence, a draft gets a warning |
| `UPLOAD_MAX_SIZE_MB` | backend | `10` (default). Sets both the multipart limit (413 before the file is read) and the upload validator's limit |
| `SEED_ADMIN_EMAIL` / `SEED_ADMIN_PASSWORD` | backend | Optional. Creates the first admin at startup only when no admin exists; harmless to leave set. Set both or neither; the password must be 12 characters to 72 bytes, or startup fails. Secret. The `local` profile seeds `admin@demo.local` / `local-admin-password` |
| `DEMO_DATA_ENABLED` | backend | `true` for the demo deployment: creates 2 demo agents, 10 customers (`@example.com`) and 20 tickets once (skipped if `alex.agent@demo.local` exists). Default `false`; the `local` profile defaults it to `true` |
| `DEMO_AGENT_PASSWORD` | backend | Required when `DEMO_DATA_ENABLED=true` (12 characters to 72 bytes, or startup fails). Login password of both demo agents (`alex.agent@demo.local`, `sam.support@demo.local`). Secret. The `local` profile uses `local-agent-password` |
| `JAVA_TOOL_OPTIONS` | backend (Render) | JVM memory flags (see §2). The Dockerfile already sets `-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:+ExitOnOutOfMemoryError`; set it on Render only to change them |
| `VITE_API_BASE_URL` | frontend (build time) | `https://<service>.onrender.com` |

Typed settings (`app.jwt.*`, `app.cors.*`, `app.ai.*`, `app.knowledge.*`; `config/*Properties`) are checked at startup. A missing or malformed value stops the app, and the error names the variable, e.g. `JWT_SECRET is not set`. The `prod` profile also sets `server.forward-headers-strategy=native` (real client IP behind Render's proxy) and a Hikari pool of 5 connections.

`.env.example` (with no real values) is committed. `.env` is gitignored. Production values live only in the Render, Vercel and GitHub secret stores.

## 4. Local development

The backend requires JDK 21 and Docker Compose. On a machine using Colima, start it with `colima start` if Docker is stopped.

```bash
docker compose up -d --wait   # Postgres 17 + pgvector on 127.0.0.1:5432
set -a; . ./.env; set +a      # exports AI_PROVIDER_API_KEY (and any DB overrides) without printing them
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

The local profile uses the Compose defaults. If you copy `.env.example` to `.env` and customize the local database settings, Compose reads `.env` automatically. Export the same settings in the shell before running Maven so the backend uses them too.

On first start the `local` profile seeds the admin `admin@demo.local` with password `local-admin-password` and the demo data (local only; the server binds to 127.0.0.1). To fill the knowledge base, upload the files in `docs/sample-kb/` as the admin; each one uses a few Gemini embedding requests from the free quota. Flyway creates the `vector` extension on startup. From another terminal, check `curl http://127.0.0.1:8080/actuator/health`. Stop the backend with Ctrl+C and run `docker compose stop` from the project root to stop PostgreSQL while keeping its data.

### Running the backend tests

```bash
cd backend && ./mvnw verify   # unit tests + Testcontainers integration tests
```

Integration tests start their own throwaway Postgres 17 + pgvector container (the Compose database is not used), so Docker must be running. **With Colima**, Testcontainers can't find the Docker socket on its own; export these first (or put them in your shell profile):

```bash
export DOCKER_HOST="unix://$HOME/.colima/default/docker.sock"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock   # socket path inside the Colima VM, used by Ryuk
```

Docker Desktop and the GitHub Actions Ubuntu runners need neither variable.

### Building and running the production image locally

`backend/Dockerfile` is a multi-stage build:
- A JDK 21 stage builds the jar with the Maven wrapper. Tests are skipped there and run in CI.
- A JRE 21 runtime stage holds Spring Boot's extracted layers and runs as a non-root `app` user (uid 10001).
- The image defaults to the `prod` profile and the memory flags above.

It needs no BuildKit features, so the classic builder on Colima works too.

```bash
cd backend && docker build -t ai-support-backend .
# Against the Compose database, with Render's port and memory limit:
docker run --rm --network ai-support-workspace_default --memory=512m -p 127.0.0.1:18080:10000 \
  -e PORT=10000 -e DATABASE_URL=jdbc:postgresql://db:5432/workspace \
  -e DATABASE_MIGRATION_URL=jdbc:postgresql://db:5432/workspace \
  -e DATABASE_USERNAME=workspace -e DATABASE_PASSWORD=workspace \
  -e JWT_SECRET="$(openssl rand -base64 32)" -e CORS_ALLOWED_ORIGINS=https://example.vercel.app \
  ai-support-backend
curl http://127.0.0.1:18080/actuator/health/readiness
```

Verified on 2026-12-06 (arm64, Colima):
- Ready in about 6 s, using about 209 MB of the 512 MB limit.
- Image size about 550 MB.
- Liveness and readiness return `UP`; other paths return 403 until Phase 3.
- A missing or malformed `JWT_SECRET` or `CORS_ALLOWED_ORIGINS` stops startup with a named error.

Render builds for amd64. The base images are multi-arch, so the same Dockerfile applies, but the first Render build (10.1) is the real check.

## 5. CI pipeline (planned: `.github/workflows/ci.yml`)

1. **On push and PR:** a backend job (`./mvnw -B verify`, which runs unit tests and Testcontainers integration tests) and a frontend job (`npm ci`, `npm run lint`, `npm run test -- --run`, `npm run build`) run in parallel.
2. The AI evaluation suite (`-Peval`) runs only manually (`workflow_dispatch`) with the API key secret.
3. Render and Vercel deploy automatically from `main` after CI passes.

## 6. Production deployment steps (planned)

1. Create a Neon project and copy both the pooled connection string (`DATABASE_URL`) and the direct one (`DATABASE_MIGRATION_URL`). Flyway will create the `vector` extension (supported on Neon).
2. Create a Render web service from the repository. Settings: Docker runtime, root `backend/`, health check path `/actuator/health/liveness`, and the env vars from §3.
3. Create a Vercel project. Settings: root `frontend/`, framework Vite, `VITE_API_BASE_URL`, and a SPA rewrite.
4. Set `CORS_ALLOWED_ORIGINS` on Render to the Vercel URL.
5. Run the verification checklist (§7) on the live URLs.

## 7. Live verification checklist (all items required before claiming "deployed")

- [ ] The frontend URL loads, and a deep link (e.g., `/tickets/1`) works.
- [ ] The cold-start screen appears and recovers when the backend is asleep.
- [ ] `/actuator/health/liveness` returns `UP`. `/actuator/health` returns `UP`, and the DB component is UP (checked as admin).
- [ ] Flyway migrations have been applied on Neon (`flyway_schema_history`).
- [ ] Admin and agent logins work. An agent gets 403 on admin endpoints and 404 on another agent's ticket.
- [ ] The audit log records the caller's real IP, not Render's proxy IP.
- [ ] Ticket creation leads to classification, then assignment.
- [ ] Document upload reaches `READY`.
- [ ] Draft generation returns citations. An off-topic ticket gives `INSUFFICIENT_CONTEXT`.
- [ ] Approve creates a reply in the thread, and the ticket status updates.
- [ ] Audit log entries are visible to the admin.
- [ ] CORS rejects an origin that isn't allowed.
- [ ] No secrets appear in the frontend bundle or the repository.

## 8. Known free-tier risks

| Risk | Mitigation |
|---|---|
| Out of memory on 512 MB during PDF ingestion | Cap file size at 10 MB, process one document at a time (ingestion executor with 1 thread), stream page by page, tune the JVM |
| Recruiter hits a cold start of about 60 s | Wake-up screen, a README note, and optionally waking the app before demos |
| Gemini free-tier quota exhausted during a demo | Cache nothing sensitive. Show friendly 503 handling. Document how to switch to the backup provider by config |
| A provider changes its free tier | Portable architecture: Docker image, plain Postgres, env-only configuration |
