package com.enterprise.knowledgeassistant;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.enterprise.knowledgeassistant.document.Document;
import com.enterprise.knowledgeassistant.document.DocumentRepository;
import com.enterprise.knowledgeassistant.document.DocumentStorage;
import com.enterprise.knowledgeassistant.document.DocumentStatus;
import com.enterprise.knowledgeassistant.ingestion.SpringAiEmbeddingService;
import com.enterprise.knowledgeassistant.security.JwtProperties;
import com.enterprise.knowledgeassistant.user.User;
import com.enterprise.knowledgeassistant.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class DocumentProcessingIntegrationTest {

    private static final Path STORAGE_DIRECTORY = createDirectory("eka-processing-files-");
    private static final Path TEMP_DIRECTORY = createDirectory("eka-processing-temp-");

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("pgvector/pgvector:pg16")
                    .withDatabaseName("processing_test")
                    .withUsername("test_user")
                    .withPassword("test_password");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DocumentRepository documentRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DocumentStorage documentStorage;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    private User owner;
    private User otherUser;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("app.documents.storage-directory", STORAGE_DIRECTORY::toString);
        registry.add("app.ingestion.temp-directory", TEMP_DIRECTORY::toString);
        registry.add("app.ingestion.chunk-size", () -> "100");
        registry.add("app.ingestion.chunk-overlap", () -> "20");
        registry.add("app.ingestion.embedding-batch-size", () -> "2");
        registry.add("spring.ai.vectorstore.type", () -> "pgvector");
    }

    @BeforeEach
    void setUp() throws IOException {
        jdbcTemplate.update("DELETE FROM document_chunks");
        documentRepository.deleteAll();
        userRepository.deleteAll();
        clearDirectory(STORAGE_DIRECTORY);
        clearDirectory(TEMP_DIRECTORY);
        reset(embeddingModel);

        owner = userRepository.saveAndFlush(new User("ingestion-owner@example.com", "unused", "Owner"));
        otherUser = userRepository.saveAndFlush(new User("ingestion-other@example.com", "unused", "Other"));
    }

    @AfterEach
    void cleanUpFiles() throws IOException {
        clearDirectory(STORAGE_DIRECTORY);
        clearDirectory(TEMP_DIRECTORY);
    }

    @Test
    void processesTextAndPersistsCorrectlySizedPgvectorChunks() throws Exception {
        Document document = createDocument(longText());
        when(embeddingModel.embed(anyList())).thenAnswer(invocation -> vectorsFor(invocation.getArgument(0)));

        JsonNode response = process(document.getId(), owner, "ROLE_USER", 200);

        assertThat(response.get("status").asText()).isEqualTo("READY");
        assertThat(response.get("chunksProcessed").asInt()).isGreaterThan(1);
        assertThat(response.get("processingStartedAt").asText()).isNotBlank();
        assertThat(response.get("processingCompletedAt").asText()).isNotBlank();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM document_chunks WHERE document_id = ?", Integer.class, document.getId()))
                .isEqualTo(response.get("chunksProcessed").asInt());
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunks
                WHERE document_id = ? AND embedding IS NOT NULL
                """, Integer.class, document.getId())).isEqualTo(response.get("chunksProcessed").asInt());
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunks
                WHERE document_id = ? AND vector_dims(embedding) = 1536
                """, Integer.class, document.getId())).isEqualTo(response.get("chunksProcessed").asInt());
        String metadata = jdbcTemplate.queryForObject("""
                SELECT metadata::text FROM document_chunks
                WHERE document_id = ? ORDER BY chunk_index LIMIT 1
                """, String.class, document.getId());
        assertThat(metadata).contains(document.getId().toString(), owner.getId().toString(),
                "source.txt", "READY", "\"chunkIndex\"");
    }

    @Test
    void failedProviderCallCleansPartialChunksAndAllowsRetry() throws Exception {
        Document document = createDocument(longText());
        when(embeddingModel.embed(anyList()))
                .thenReturn(vectorsFor(List.of("first batch", "second batch")))
                .thenThrow(new IllegalStateException("private provider response"));

        JsonNode failed = process(document.getId(), owner, "ROLE_USER", 200);
        assertThat(failed.get("status").asText()).isEqualTo("FAILED");
        assertThat(failed.get("processingError").asText()).isEqualTo("Embedding provider request failed");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM document_chunks WHERE document_id = ?", Integer.class, document.getId()))
                .isZero();
        assertThat(documentRepository.findById(document.getId()).orElseThrow().getStatus())
                .isEqualTo(DocumentStatus.FAILED);

        reset(embeddingModel);
        when(embeddingModel.embed(anyList())).thenAnswer(invocation -> vectorsFor(invocation.getArgument(0)));
        JsonNode retried = process(document.getId(), owner, "ROLE_USER", 200);

        assertThat(retried.get("status").asText()).isEqualTo("READY");
        assertThat(retried.get("processingError").isNull()).isTrue();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM document_chunks WHERE document_id = ?
                """, Integer.class, document.getId())).isEqualTo(retried.get("chunksProcessed").asInt());
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(DISTINCT chunk_index) FROM document_chunks WHERE document_id = ?
                """, Integer.class, document.getId())).isEqualTo(retried.get("chunksProcessed").asInt());
    }

    @Test
    void hidesOtherOwnersDocumentsAndReturnsExistingProcessingStateForDuplicates() throws Exception {
        Document document = createDocument(longText());

        mockMvc.perform(post("/api/v1/documents/{id}/process", document.getId())
                        .with(bearer(token(otherUser, "ROLE_USER"))))
                .andExpect(status().isNotFound());

        document.startProcessing(Instant.now());
        documentRepository.saveAndFlush(document);
        process(document.getId(), owner, "ROLE_USER", 202);
        verify(embeddingModel, org.mockito.Mockito.never()).embed(anyList());

        JsonNode adminResult = process(document.getId(), otherUser, "ROLE_ADMIN", 202);
        assertThat(adminResult.get("alreadyInProgress").asBoolean()).isTrue();
    }

    @Test
    void completedDocumentsAreIdempotentAndDoNotCallTheEmbeddingModelAgain() throws Exception {
        Document document = createDocument(longText());
        when(embeddingModel.embed(anyList())).thenAnswer(invocation -> vectorsFor(invocation.getArgument(0)));

        process(document.getId(), owner, "ROLE_USER", 200);
        reset(embeddingModel);
        JsonNode repeated = process(document.getId(), owner, "ROLE_USER", 200);

        assertThat(repeated.get("status").asText()).isEqualTo("READY");
        assertThat(repeated.get("alreadyCompleted").asBoolean()).isTrue();
        verify(embeddingModel, org.mockito.Mockito.never()).embed(anyList());
    }

    @Test
    void semanticSearchScopesUserResultsInPostgresAndAllowsAdminSearchAcrossOwners() throws Exception {
        Document ownDocument = createDocument(longText(), owner, "owner-source.txt");
        Document otherDocument = createDocument(longText(), otherUser, "other-source.txt");
        when(embeddingModel.embed(anyList())).thenAnswer(invocation -> vectorsFor(invocation.getArgument(0)));
        when(embeddingModel.embed("retention requirements")).thenReturn(vectorsFor(List.of("query")).getFirst());
        process(ownDocument.getId(), owner, "ROLE_USER", 200);
        process(otherDocument.getId(), otherUser, "ROLE_USER", 200);

        String userResponse = search(owner, "ROLE_USER");
        JsonNode userResults = objectMapper.readTree(userResponse);
        assertThat(userResults.get("results").size()).isGreaterThan(0);
        assertThat(userResults.get("results").toString()).contains(ownDocument.getId().toString());
        assertThat(userResults.get("results").toString()).doesNotContain(otherDocument.getId().toString());
        assertThat(userResults.get("results").get(0).get("similarityScore").isNumber()).isTrue();

        String adminResponse = search(otherUser, "ROLE_ADMIN");
        JsonNode adminResults = objectMapper.readTree(adminResponse).get("results");
        assertThat(adminResults.toString()).contains(ownDocument.getId().toString(), otherDocument.getId().toString());
    }

    private Document createDocument(String text) {
        return createDocument(text, owner, "source.txt");
    }

    private Document createDocument(String text, User documentOwner, String filename) {
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        String key = documentStorage.store(new ByteArrayInputStream(content), ".txt");
        return documentRepository.saveAndFlush(new Document(
                documentOwner, filename, "text/plain", key, content.length));
    }

    private String search(User user, String role) throws Exception {
        return mockMvc.perform(post("/api/v1/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"query":"retention requirements","topK":5,"similarityThreshold":0.1}
                                """)
                        .with(bearer(token(user, role))))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private JsonNode process(UUID documentId, User user, String role, int expectedStatus) throws Exception {
        byte[] body = mockMvc.perform(post("/api/v1/documents/{id}/process", documentId)
                        .with(bearer(token(user, role))))
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.documentId").value(documentId.toString()))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
        return objectMapper.readTree(body);
    }

    private String token(User user, String role) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("roles", List.of(role))
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private RequestPostProcessor bearer(String token) {
        return request -> {
            request.addHeader("Authorization", "Bearer " + token);
            return request;
        };
    }

    private List<float[]> vectorsFor(List<String> texts) {
        return texts.stream().map(text -> {
            float[] vector = new float[SpringAiEmbeddingService.VECTOR_DIMENSIONS];
            vector[0] = text.length();
            return vector;
        }).toList();
    }

    private String longText() {
        return ("This is a representative paragraph for the ingestion integration test. "
                + "It verifies that chunk boundaries and overlap are honored. ").repeat(8);
    }

    private void clearDirectory(Path directory) throws IOException {
        Files.createDirectories(directory);
        try (var paths = Files.list(directory)) {
            for (Path path : paths.toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static Path createDirectory(String prefix) {
        try {
            return Files.createTempDirectory(prefix);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
