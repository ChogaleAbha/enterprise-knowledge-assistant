# Phase 6 — RAG Question-Answering Plan

## Inspection findings

- No `AGENTS.md` files are present. Read `README.md`, `ARCHITECTURE.md`, `IMPLEMENTATION_PLAN.md`, the Maven manifest, Docker Compose file, application configuration, and all five Flyway migrations.
- The project uses Java 21, Spring Boot 3.4.5, Spring AI 1.0.0, PostgreSQL 16/pgvector, JPA, Flyway, JWT resource-server security, and Testcontainers. The existing OpenAI model and PgVectorStore starters are already dependencies.
- `User` maps to `users`; `Document` maps to `documents` and has a lazy `owner` relation. The signed JWT subject is the user UUID. Existing authenticated controllers derive identity from that subject rather than request data.
- Ingestion already extracts, chunks, embeds, and writes chunk rows through `DocumentProcessingService`, `SpringAiEmbeddingService`, and `DocumentChunkWriter`. `document_chunks` has its own UUID, `document_id`, `chunk_index`, text, vector, and JSONB metadata. V5 supplies owner/document/status and source metadata and an index for metadata filtering.
- `SemanticSearchService` already uses Spring AI `VectorStore.similaritySearch`, which embeds the query via the configured store, applies top-K and similarity threshold, and filters `READY` chunks plus `ownerId` for regular users in the vector-store query. Its administrator mode deliberately searches across owners; the RAG flow must always use owner-scoped mode, including for administrators.
- Search results already contain document ID/name, chunk index, text, score, page, and section. They currently omit the chunk row UUID.
- Chat generation is not implemented. `spring.ai.model.chat` is `none`; `OPENAI_API_KEY` is optional/blank by default. There is no `ChatModel`/`ChatClient` bean configuration or chat provider setting in application code.
- The V1 migration creates `conversations` and `chat_messages`, but the `conversation` package contains only `package-info.java`: no entities, repositories, services, or APIs exist. Conversation persistence is not ready to reuse and is unnecessary for this phase.
- Existing errors use `ApiError` and `GlobalExceptionHandler`; authentication is globally required except for the documented public endpoints. Existing controllers use JWT principals and role annotations. Integration tests use MockMvc, signed test JWTs, PostgreSQL Testcontainers, and mock provider beans; Testcontainers tests are disabled when Docker is unavailable.
- A `GroundedAnswerPromptBuilder` and focused test already exist in the working tree from the preceding task. They use Spring AI `Prompt`, system/user messages, JSON-serialized sources, and grounded-answer instructions, but do not yet bound/deduplicate context or invoke a model.
- The initial `git status` reports all repository files as untracked, not only the in-progress prompt files. This must be resolved before safely preparing a focused commit; do not stage the whole repository implicitly.

## Reusable components

- Reuse `SemanticSearchService`, `SearchProperties`, and the configured PgVectorStore for owner-filtered, READY-only retrieval; do not add another embedding/search path or vector schema.
- Reuse `SearchResult` source metadata and extend its mapping with the existing vector document ID if a UUID chunk reference is needed in the RAG response.
- Reuse `GroundedAnswerPromptBuilder` and refine it to accept only context entries selected by the context builder.
- Reuse JWT subject identity, `ApiError`, `GlobalExceptionHandler`, Springdoc, provider starters, and the existing Testcontainers/JWT test patterns.
- Do not add a persistence-backed conversation workflow in this phase.

## Components to add or extend

- Add a validated question request DTO, answer response DTO, source-reference DTO, and authenticated `POST /api/v1/rag/ask` controller.
- Add a `rag` orchestration service that calls semantic search with the authenticated UUID and administrator mode forced off, builds bounded context, skips chat invocation when nothing relevant is returned, then calls the configured Spring AI `ChatModel`.
- Add a context builder and validated `app.rag` properties for a maximum context size. It should deduplicate repeated passage text, preserve document/chunk/location identity and score, and include only passages actually sent to the model.
- Extend the existing prompt builder to receive that bounded context and keep untrusted content JSON-escaped. Cite only generated source IDs present in the prompt.
- Add safe, sanitized handling for unavailable chat configuration and chat-provider failures, with structured logs that avoid question and passage contents.
- Configure chat model activation and model options through environment-backed Spring AI settings while preserving the current disabled-by-default provider posture. Missing required AI providers must produce a clear service-unavailable error, never a fallback answer.
- Add OpenAPI operation/response documentation consistent with the existing REST contract.

## Proposed API

`POST /api/v1/rag/ask` accepts `{"question":"..."}` with nonblank validation and a 2,000-character maximum consistent with the search service's configured query limit. The current JWT subject is the only identity source; there is no user/document ID in the request.

Return HTTP 200 with the original question, grounded answer, and source references containing document ID/name, chunk identity/index, page/section where available, relevance score, and the included excerpt. When no relevant chunks exist, return an explicit insufficient-information answer with an empty source list and do not call the chat model.

## Retrieval, context, and security

- Search using existing configured top-K and similarity-threshold defaults; do not introduce hardcoded business retrieval limits. Keep the existing READY filter and database-side `ownerId` filter.
- Always call retrieval as a regular user even when the JWT has an administrator role. The endpoint must not expose other users' document names, excerpts, IDs, or metadata.
- Build context only from retrieved chunks, within the configured maximum; deduplicate repeated text and retain source metadata. Prompt citations and response sources must refer only to chunks included in that context.
- Preserve global authentication rules and existing public routes. Do not accept client-supplied identity or rely on controller-only filtering.

## Database changes

None expected. The existing chunk vector, relational chunk UUID, ownership relation, READY state, and JSONB metadata are sufficient. Do not add conversation persistence or migrations.

## Configuration

- Reuse existing `SEARCH_DEFAULT_TOP_K`, `SEARCH_MAX_TOP_K`, and `SEARCH_DEFAULT_SIMILARITY_THRESHOLD` settings.
- Add a validated maximum-context setting under `app.rag` with an environment-backed default.
- The existing chat model is disabled (`spring.ai.model.chat=none`). Add an environment-backed provider/model selection using the existing OpenAI starter and API-key convention, defaulting to disabled; do not commit credentials.
- Keep embedding/vector defaults unchanged. Missing chat/embedding/vector configuration must fail through sanitized service-unavailable responses.

## Test plan

- Unit tests for context ordering/metadata, duplicate suppression, size limits, empty context, and prompt grounding/untrusted-content instructions.
- RAG service tests for search-to-context-to-model flow, the exact question, returned source correspondence, no-result short-circuit, missing providers, and safe model failure handling.
- Retrieval tests for configured top-K/threshold and owner/READY filters, including the forced owner-only RAG behavior.
- MockMvc tests for valid authenticated requests, source-bearing responses, blank/oversized questions, and unauthenticated requests.
- PostgreSQL/pgvector Testcontainers coverage for user isolation, including proving that another user's document name/text/metadata never appears in RAG results. Use the existing test JWT and mock-provider conventions.
- Run focused tests, existing retrieval/ingestion/security regressions, Maven verification, and `git diff --check` once implementation is approved and a Java 21/Maven toolchain is available.

## Current validation constraints

At inspection time, no tests had been run. The current shell has no `mvn` command and defaults to Java 11 (Java 17 is installed separately); this project requires Java 21. Docker server 29.10.1 is available, but Testcontainers tests remain unrun without the build toolchain.

## Implementation report

- **Architecture:** Added the authenticated `/api/v1/rag/ask` flow. It uses `SemanticSearchService` for all retrieval and passes the authenticated JWT subject with administrator mode forced off.
- **Reuse:** Existing PgVectorStore, query embedding path, search configuration/thresholds, JWT security, exception response conventions, and chunk metadata are reused. The returned Spring AI document UUID is now preserved as `chunkId` in `SearchResult`.
- **New components:** RAG configuration/properties, bounded context/source records and builder, question/answer/source DTOs, prompt-builder integration, orchestration service, controller, and sanitized provider exception handling.
- **Retrieval and context:** Existing top-K and similarity settings apply. Only owner-owned READY chunks reach context construction. Duplicate normalized passage text is omitted; serialized context is capped by `RAG_MAX_CONTEXT_CHARACTERS` (default 12000). No relevant/included context returns an insufficient-information answer without calling chat.
- **Prompt:** Existing grounded system instructions are retained. The bounded sources are JSON-serialized as untrusted reference data, and the model is instructed to cite only supplied source IDs.
- **Security:** Controller requires USER or ADMIN JWT roles and derives identity only from the JWT subject. Retrieval is owner-only even for administrators; the integration test includes a client-supplied `ownerId` and asserts another user's name, ID, excerpt, and context are absent.
- **Database/conversations:** No schema migration or conversation persistence added. Existing conversation tables have no application-layer entity/repository/service and remain unused.
- **Configuration:** `CHAT_PROVIDER=none` and `CHAT_MODEL=gpt-4o-mini` are environment-backed; enabling OpenAI chat requires `CHAT_PROVIDER=openai` and the existing `OPENAI_API_KEY`. `RAG_MAX_CONTEXT_CHARACTERS` controls context size. Existing embedding/vector defaults remain unchanged.
- **Tests added:** Context builder and prompt unit tests, orchestration service tests, and an authenticated PostgreSQL/pgvector MockMvc integration test covering isolation and invalid/unauthenticated requests.
- **Validation:** Static reference and whitespace searches found no stale prompt-builder calls or trailing whitespace. Maven tests and compilation were not run: no Maven executable or wrapper scripts are present, `JAVA_HOME` is Java 11, only Java 17 was additionally located, and the project requires Java 21. Docker server 29.10.1 is available, but the Testcontainers suite is unrun.
- **Git/commit:** The `.git` directory has no `HEAD` commit, tracked files, or remotes; all project files are untracked. No files were staged and no commit was created. Safest recovery is to restore the intended repository metadata or clone its canonical source before attempting any focused commit.
- **Known limitation:** Full build/test verification and a focused commit remain blocked by the missing Java 21/Maven toolchain and absent Git baseline.
