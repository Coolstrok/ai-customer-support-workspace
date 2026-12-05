# AI Customer-Support Workspace

> **Project status: backend foundation.** The Spring Boot backend starts against local PostgreSQL with pgvector. Ticket, AI, and frontend features are planned.

A full-stack support platform in which AI helps human agents: it classifies incoming tickets, retrieves relevant knowledge-base content, and drafts replies **grounded in cited sources**. **No AI-generated reply reaches a customer without a human approving it.**

## Planned features

- **Role-based access:** `ADMIN` and `SUPPORT_AGENT`, with JWT authentication and authorization enforced on the backend.
- **Tickets and customers:** a status workflow, assignment, escalation, message threads and optimistic locking.
- **AI classification:** category and priority from structured LLM output, a confidence score, manual override, and a fallback on failure.
- **Knowledge base and RAG:** PDF, TXT and Markdown ingestion, then chunking, embeddings and pgvector similarity search.
- **Grounded drafts:** citations are validated on the server against what was actually retrieved, and the system refuses and escalates when context is insufficient.
- **Human-in-the-loop approval:** edit, approve or reject. Both the original AI text and the final text are kept.
- **Audit log and dashboard:** a trail of every important action, plus AI quality metrics (approval rate, edit rate, refusal rate).
- **AI evaluation suite:** golden datasets that measure classification accuracy, retrieval recall@k and the correct-refusal rate.

## Tech stack

| Layer | Technology |
|---|---|
| Frontend | React, TypeScript, Vite, Tailwind CSS, React Router, Axios |
| Backend | Java 21, Spring Boot 4, Spring Security, Spring Data JPA, Spring Validation, Spring AI 2 |
| Data | PostgreSQL + pgvector, Flyway |
| AI | Gemini (chat + embeddings) through Spring AI abstractions; the provider can be switched |
| Infrastructure | Docker, Docker Compose, GitHub Actions, Vercel, Render, Neon (free tiers) |

## Architecture at a glance

```mermaid
flowchart LR
    FE[React SPA] -->|JWT REST| BE[Spring Boot modular monolith]
    BE --> DB[(Postgres + pgvector)]
    BE --> AI[LLM + embeddings via Spring AI]
```

## Documentation

| Document | Purpose |
|---|---|
| [SRS.md](SRS.md) | Requirements |
| [ARCHITECTURE.md](ARCHITECTURE.md) | System design, workflows, decisions |
| [DATABASE.md](DATABASE.md) | Schema and relationships |
| [API_DOCUMENTATION.md](API_DOCUMENTATION.md) | REST API contract |
| [DEPLOYMENT.md](DEPLOYMENT.md) | Free-tier deployment and environment variables |
| [TASKS.md](TASKS.md) | Implementation checklist and progress |

## Local setup

Run these commands from the project root with JDK 21 and Docker Compose:

```bash
docker compose up -d --wait
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

In another terminal, run `curl http://127.0.0.1:8080/actuator/health`. The response should be `{"status":"UP"}`. See [DEPLOYMENT.md §4](DEPLOYMENT.md#4-local-development) for configuration and shutdown.

## Live demo

Not deployed yet.
