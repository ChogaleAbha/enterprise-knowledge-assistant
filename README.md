# Enterprise Knowledge Assistant

Java 21 / Spring Boot 3 modular-monolith foundation for an authenticated enterprise document Q&A application. It provides registration, login, signed JWT authentication, user profiles, secure document upload and owner-scoped management, document extraction/chunking/embedding, PostgreSQL/pgvector persistence, authenticated semantic search, and grounded answers over each user's documents. Persistent conversation workflows remain future work.

## Requirements

- JDK 21
- Maven 3.9+
- Docker Compose

## Local setup

1. Copy `.env.example` to `.env`. Replace `DB_PASSWORD` and `JWT_SECRET_BASE64`; the JWT value must be Base64 encoding of at least 32 random bytes. If host port 5432 is occupied, set `DB_PORT` to an available port and update the port in `DB_URL` to match. Set `DOCUMENT_STORAGE_DIR` to a persistent writable directory for uploaded files. To process documents and enable semantic search or RAG retrieval, set `EMBEDDING_PROVIDER=openai`, `VECTOR_STORE_PROVIDER=pgvector`, and provide `OPENAI_API_KEY`. To generate answers when relevant context is found, also set `CHAT_PROVIDER=openai`; `CHAT_MODEL` selects the OpenAI chat model. Providers remain disabled by default.
2. Start PostgreSQL with pgvector:

   ```sh
   docker compose up -d postgres
   ```

3. Build and test:

   ```sh
   mvn clean verify
   ```

   The database integration test starts a disposable pgvector PostgreSQL container when Docker is available; it is skipped when Docker is unavailable.

4. Run the application with the development profile:

   ```sh
   mvn spring-boot:run
   ```

Flyway applies `src/main/resources/db/migration` at startup. Spring Boot imports the optional `.env` file as properties; credentials are not committed. The initial local database uses the same configured database username/password as the Compose service. Spring AI 1.0.0 uses the configured embedding provider; the OpenAI setup uses `text-embedding-3-small` with 1536 dimensions to match the pgvector schema.

## Endpoints

- `GET /api/v1/health` — public application health response
- `POST /api/v1/auth/register` — create a default `USER` account
- `POST /api/v1/auth/login` — authenticate and receive a bearer JWT
- `GET /api/v1/users/me` — authenticated user profile
- `POST /api/v1/documents` — authenticated multipart upload (`file` field; PDF, DOCX, TXT)
- `GET /api/v1/documents` — list the authenticated user's documents (`page`, `size`, `sortBy`, `direction`)
- `GET /api/v1/documents/{id}` — retrieve document metadata (owner or admin)
- `GET /api/v1/documents/{id}/download` — download the original file (owner or admin)
- `DELETE /api/v1/documents/{id}` — delete the document and its stored file (owner or admin)
- `POST /api/v1/documents/{id}/process` — extract, chunk, and embed an uploaded document (owner or admin)
- `POST /api/v1/search` — retrieve relevant chunks from READY documents (users see their own documents; admins search across all owners)
- `POST /api/v1/rag/ask` — answer a question using only relevant READY chunks belonging to the authenticated user; includes source references
- `GET /actuator/health` — Spring Boot health, including database connectivity
- `GET /swagger-ui.html` — OpenAPI UI
- `GET /v3/api-docs` — OpenAPI document

Registration, login, health, and API documentation are public. Other application routes require a valid HS256 bearer token. Email addresses are trimmed and lower-cased; passwords are stored using BCrypt. JWT signing uses the externally supplied `JWT_SECRET_BASE64`, which must encode at least 32 random bytes. Tokens default to 15 minutes; configure `JWT_ACCESS_TOKEN_TTL` and `JWT_ISSUER` as needed.

Uploads are limited to 20 MB by default (`DOCUMENT_MAX_FILE_SIZE`) and stored outside PostgreSQL using UUID-based keys in `DOCUMENT_STORAGE_DIR` (default `./data/documents`). The multipart request limit defaults to 21 MB (`DOCUMENT_MAX_REQUEST_SIZE`). V3 adds document processing-error metadata without modifying V1 or V2. Deletion marks a document unavailable before removing the file and row; a failed storage deletion leaves a tombstone so a later DELETE can retry. Back up the configured storage directory together with the database.

Ingestion settings: `DOCUMENT_CHUNK_SIZE` defaults to 1200 characters, `DOCUMENT_CHUNK_OVERLAP` to 200 characters, `EMBEDDING_BATCH_SIZE` to 64 texts, and temporary extraction files use `DOCUMENT_PROCESSING_TEMP_DIR` (defaults to the JVM temp directory). Chunking is character-based, not tokenizer-based; paragraph and word boundaries are preferred where practical. PDF page numbers and DOCX heading sections are stored in chunk metadata. Spring AI retries are configurable with `EMBEDDING_MAX_ATTEMPTS`, `EMBEDDING_RETRY_INITIAL_INTERVAL`, `EMBEDDING_RETRY_MULTIPLIER`, and `EMBEDDING_RETRY_MAX_INTERVAL`. V4 adds processing timestamps. V5 backfills owner and source metadata and adds a JSONB GIN index for database-side search filters; the existing chunk table, foreign key, uniqueness constraint, cosine HNSW index, and `vector(1536)` schema are reused.

Semantic search uses Spring AI 1.0.0 `PgVectorStore` in search-only mode against `document_chunks`; ingestion continues to use the existing writer because the vector-store `add()` operation does not populate this schema's required document relation and ordering columns. Ownership and READY-state filters are applied by PostgreSQL before results are returned. Similarity uses cosine distance to match the existing HNSW index. Configure `SEARCH_DEFAULT_TOP_K` (5), `SEARCH_MAX_TOP_K` (20), `SEARCH_MIN_QUERY_LENGTH` (3), `SEARCH_MAX_QUERY_LENGTH` (2000), and `SEARCH_DEFAULT_SIMILARITY_THRESHOLD` (0.55). Search requests may override top-K and threshold and optionally filter by page number or section.

RAG uses the same retrieval settings but always applies the authenticated user's owner filter, including for administrators. Retrieved passages are deduplicated and bounded by `RAG_MAX_CONTEXT_CHARACTERS` (default 12000); only included passages are sent to the model and returned as sources. The prompt treats passage text as untrusted data and asks for citations using the returned source IDs. The chat provider defaults to `none`; when relevant context exists but no chat model is configured, the endpoint returns a sanitized service-unavailable response. No conversation history is persisted.

## Packages

`config`, `security`, `user`, `document`, `ingestion`, `ai`, `rag`, `search`, `conversation`, `audit`, and `common` are the domain boundaries. The root package contains the Spring Boot application; `health` contains the operational endpoint.

## React client

The React/TypeScript frontend is intentionally deferred. The REST API and OpenAPI endpoints provide the integration boundary for that later phase.
