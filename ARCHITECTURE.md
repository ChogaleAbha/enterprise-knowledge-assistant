# Architecture

## Current foundation

The application is a modular monolith: one Spring Boot deployment and one PostgreSQL database, with package boundaries representing business capabilities. Dependencies should point inward toward domain/application logic; adapters such as persistence, HTTP, and AI provider integrations should not leak into unrelated modules.

```text
HTTP / Spring Security
        |
  application modules
  | user | document | ingestion | ai | rag |
  | conversation | audit | common |
        |
 PostgreSQL + pgvector
```

The root namespace is `com.enterprise.knowledgeassistant`. The `health` package is a small operational API boundary. Authentication, document upload/management, synchronous extraction/chunking/embedding, semantic retrieval, and owner-scoped grounded question answering are implemented; conversation persistence and audit workflows remain future phases.

## Runtime and persistence

- Java 21 and Spring Boot 3.4.5.
- Spring MVC REST API; DTOs are the HTTP contract, not JPA entities.
- Stateless Spring Security OAuth2 resource-server configuration signs and validates HS256 JWTs using an externally supplied Base64 secret of at least 256 bits. The bearer-token authentication filter validates tokens and maps the signed role claim to Spring authorities.
- Spring Data JPA with Hibernate schema validation; Flyway exclusively owns schema changes.
- PostgreSQL 16 with pgvector. `document_chunks.embedding` is sized for 1536-dimensional embeddings and has a cosine HNSW index. Spring AI's OpenAI embedding starter is opt-in; its configured `text-embedding-3-small` vectors use the schema's 1536 dimensions.
- Spring AI 1.0.0's PgVectorStore searches the existing `document_chunks` table only; the ingestion writer remains responsible for writes to preserve required relational fields.
- Actuator exposes health and info; Springdoc provides OpenAPI UI and API docs.
- Environment-specific values come from environment variables. `.env` is ignored by Git.

## Database model

- `users`: identity, normalized case-insensitive email uniqueness, BCrypt password hash, role and enabled state.
- `documents`: owner, file metadata, storage key, ingestion state.
- `document_chunks`: ordered text chunks, JSON metadata and pgvector embeddings.
- `conversations`: user-owned conversation metadata.
- `chat_messages`: ordered user/assistant/system messages and citation metadata.
- `audit_logs`: user-attributed events, resource references and structured details.

Foreign keys define ownership and lifecycle behavior. UUID primary keys, timestamp-with-time-zone columns, check constraints, and query indexes are applied in the initial migration. Document bytes are kept outside PostgreSQL behind the `DocumentStorage` abstraction; the current adapter stores UUID-keyed files under the configurable `app.documents.storage-directory`. Upload validation checks size, extension/MIME pairing, and basic file signatures.

## Document lifecycle and ingestion flow

Document upload persists metadata and the external file under the authenticated owner. Lists are owner-scoped; details, downloads, deletion, and processing are owner-scoped with an administrator override and return 404 for inaccessible IDs. Deletion first commits a `DELETED` tombstone, removes the stored file, and then removes the row; the tombstone makes storage failures retryable. The database cascades document chunk cleanup when the row is removed.

`POST /api/v1/documents/{id}/process` uses a row lock to claim eligible documents. Processing happens outside a long-running database transaction; embedding requests and chunk persistence run in bounded batches. Chunk batches are replaced idempotently and become queryable only after the document reaches `READY`. Failures remove partial chunks, retain a sanitized error, and mark the document `FAILED` for retry. `READY` represents successful completion in the existing V1 status constraint. The endpoint delegates to an ingestion service rather than embedding work in the controller, so the trigger can later be moved to an executor without changing extraction or persistence contracts.

## Semantic retrieval

`POST /api/v1/search` generates a question embedding through Spring AI and searches the existing pgvector table with cosine similarity. Search filters require `documentStatus=READY`; normal users also require a matching `ownerId`, enforced in the pgvector JSONB filter inside PostgreSQL. Administrators may search READY chunks across owners, matching their document-management access. V5 backfills these metadata keys for existing chunks and creates a JSONB GIN index. Ingestion stores the owner, source document ID/name, chunk order, and processing state with every chunk; state transitions update the chunk state metadata transactionally. Optional page and section filters are also applied in the database. The response exposes source references and similarity scores, but not internal owner or status metadata.

The existing table has extra required `document_id` and `chunk_index` columns beyond Spring AI's standard vector-store schema. Consequently PgVectorStore is deliberately configured only for search; calling its `add()` operation would not satisfy those constraints. The ingestion `DocumentChunkWriter` continues to write all required fields. Search provider configuration is opt-in (`VECTOR_STORE_PROVIDER=pgvector`, plus the chosen embedding provider); schema creation is disabled so Spring AI does not create a second vector table.

PDFs are parsed page by page with PDFBox; DOCX paragraphs/headings are read with Apache POI; TXT is decoded as UTF-8. Inputs are staged in a temporary file to avoid retaining whole binary files in heap. Chunking uses configurable character lengths (not model tokens), prefers paragraph/word boundaries, and preserves page/section hints in JSON metadata.

`POST /api/v1/rag/ask` reuses semantic retrieval with an owner filter derived from the authenticated JWT subject, including for administrators. It assembles deduplicated context up to the configured character limit, invokes the opt-in Spring AI chat model only when context is available, and returns references to the passages included in the prompt. The system prompt treats retrieved text as untrusted data and constrains answers to those sources. Conversation history is not persisted; the existing conversation tables are not yet integrated with application entities or services.

## Security and operations

Registration, login, health, Swagger UI and OpenAPI document routes are public; other application routes require bearer JWTs. Registration always assigns `ROLE_USER`; `ROLE_ADMIN` is supported for trusted administrative provisioning, not self-assignment. Production deployments must provide a strong secret through a managed secret store, configure issuer/expiry policy, restrict health details, and use TLS. Upload limits and persistent storage location are configurable; production storage should use a durable volume or replace the filesystem adapter with managed object storage.
