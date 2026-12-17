# Implementation Plan

## Phase 1 — Project foundation (complete)

- Establish Maven/Java 21, Spring Boot, Spring AI, persistence, security, Flyway, Actuator, and OpenAPI dependencies.
- Create modular package boundaries and environment-specific configuration.
- Run PostgreSQL 16 with pgvector through Docker Compose.
- Create the initial relational schema, constraints, and indexes through Flyway.
- Add the public health endpoint, API error handling, JWT resource-server baseline, and unit/integration test foundations.
- Verify compilation, tests, and live database connectivity in an environment with JDK 21, Maven, and Docker.

## Phase 2 — User authentication and authorization (complete)

- Implement validated registration and login DTOs, BCrypt password storage, normalized unique email identity, and JWT access-token issuance/validation.
- Expose the authenticated user's profile and map signed user roles to Spring Security authorities.
- Cover API authentication/authorization, validation, duplicate identities, credential failures, and database migration behavior with tests.

## Phase 3 — Document upload and management (complete)

- Add the V3 processing-error field while preserving V1/V2.
- Add owner-scoped upload, pagination, metadata, download, and deletion APIs with administrator access to individual documents.
- Validate file size, extension, MIME type, and basic signatures; keep bytes in configurable filesystem storage, not PostgreSQL.
- Make deletion retryable through a tombstone and cover API behavior using Testcontainers.

## Phase 4 — Document extraction, chunking, and embeddings (complete)

- Extract PDF/DOCX/TXT content, normalize it, and create configurable paragraph-aware character chunks with overlap and source metadata.
- Generate 1536-dimensional embeddings through Spring AI in bounded batches; OpenAI model activation and credentials are configurable.
- Persist chunk text/metadata/vectors with retry-safe status transitions, timestamps, failure state, ownership checks, and duplicate-processing protection.
- Verify extraction, chunking, embedding failures/retries, and pgvector persistence with focused unit and Testcontainers tests.

## Phase 5 — Semantic retrieval (complete)

- **Semantic retrieval (complete):** integrate Spring AI 1.0.0 PgVectorStore for cosine search over the existing chunk table, with database-side owner/READY filters, configurable limits and thresholds, optional source metadata filters, and source-rich results.
- **Search API (complete):** expose authenticated `POST /api/v1/search`; regular users are limited to their own documents, while administrators may search across owners.
- **Schema compatibility (complete):** add V5 metadata backfill and a JSONB GIN index without changing V1–V4 or creating another vector table. Keep the existing chunk writer for inserts because the standard vector-store writer does not populate the table's required document and chunk-order fields.

## Phase 6 — RAG question answering workflow (complete)

- Add authenticated `POST /api/v1/rag/ask`, reusing semantic search with owner-only and READY-state database filters for every role.
- Build deduplicated, bounded context from retrieved chunks; generate grounded answers through the opt-in Spring AI 1.0.0 ChatModel and return references only for passages included in the prompt.
- Keep chat disabled by default and return sanitized provider errors; do not persist conversation history or add schema migrations.

## Phase 7 — Hardening and frontend

- Add rate limits, observability, retention policies, security reviews, and operational deployment configuration.
- Build the React/TypeScript client against the documented API.
- Validate end-to-end flows, performance, migrations, backup/restore, and production readiness.
