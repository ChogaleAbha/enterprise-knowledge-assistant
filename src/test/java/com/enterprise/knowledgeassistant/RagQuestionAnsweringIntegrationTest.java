package com.enterprise.knowledgeassistant;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.enterprise.knowledgeassistant.document.Document;
import com.enterprise.knowledgeassistant.document.DocumentRepository;
import com.enterprise.knowledgeassistant.document.DocumentStatus;
import com.enterprise.knowledgeassistant.ingestion.DocumentChunkWriter;
import com.enterprise.knowledgeassistant.ingestion.EmbeddedTextChunk;
import com.enterprise.knowledgeassistant.ingestion.SpringAiEmbeddingService;
import com.enterprise.knowledgeassistant.ingestion.TextChunk;
import com.enterprise.knowledgeassistant.security.JwtProperties;
import com.enterprise.knowledgeassistant.user.User;
import com.enterprise.knowledgeassistant.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
class RagQuestionAnsweringIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("pgvector/pgvector:pg16")
                    .withDatabaseName("rag_test")
                    .withUsername("test_user")
                    .withPassword("test_password");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DocumentRepository documentRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DocumentChunkWriter chunkWriter;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoBean
    private ChatModel chatModel;

    private User owner;
    private User otherUser;
    private User administrator;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.ai.vectorstore.type", () -> "pgvector");
    }

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM document_chunks");
        documentRepository.deleteAll();
        userRepository.deleteAll();
        reset(embeddingModel, chatModel);

        owner = userRepository.saveAndFlush(new User("rag-owner@example.com", "unused", "Owner"));
        otherUser = userRepository.saveAndFlush(new User("rag-other@example.com", "unused", "Other"));
        administrator = userRepository.saveAndFlush(new User("rag-admin@example.com", "unused", "Admin"));
    }

    @Test
    void authenticatedUserReceivesOnlyTheirOwnSourcesAndClientIdentityIsIgnored() throws Exception {
        Document ownDocument = createReadyDocument(
                owner, "owner-policy.txt", "Owner-only retention policy passage.");
        Document otherDocument = createReadyDocument(
                otherUser, "other-secret.txt", "Other user's confidential passage.");

        when(embeddingModel.embed("What responsibilities are documented?"))
                .thenReturn(queryVector());
        when(chatModel.call(any(Prompt.class))).thenReturn(chatResponse("Owner policy [S1]."));

        String responseBody = mockMvc.perform(post("/api/v1/rag/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "What responsibilities are documented?",
                                  "ownerId": "%s"
                                }
                                """.formatted(otherUser.getId()))
                        .with(bearer(token(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Owner policy [S1]."))
                .andExpect(jsonPath("$.sources.length()").value(1))
                .andExpect(jsonPath("$.sources[0].documentId").value(ownDocument.getId().toString()))
                .andExpect(jsonPath("$.sources[0].documentName").value("owner-policy.txt"))
                .andExpect(jsonPath("$.sources[0].sourceId").value("S1"))
                .andExpect(jsonPath("$.sources[0].chunkId").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode response = objectMapper.readTree(responseBody);
        assertThat(response.toString())
                .contains(ownDocument.getId().toString(), "Owner-only retention policy passage.")
                .doesNotContain(otherDocument.getId().toString(), "other-secret.txt",
                        "Other user's confidential passage.");

        var promptCaptor = org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());
        String promptContent = promptCaptor.getValue().getInstructions().get(1).getText();
        assertThat(promptContent)
                .contains(ownDocument.getId().toString(), "Owner-only retention policy passage.")
                .doesNotContain(otherDocument.getId().toString(), "other-secret.txt",
                        "Other user's confidential passage.");
    }

    @Test
    void administratorCannotRetrieveAnotherUsersDocument() throws Exception {
        createReadyDocument(otherUser, "other-secret.txt", "Other user's confidential passage.");
        when(embeddingModel.embed("What responsibilities are documented?"))
                .thenReturn(queryVector());

        mockMvc.perform(post("/api/v1/rag/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"What responsibilities are documented?\"}")
                        .with(bearer(token(administrator, "ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(
                        "The available documents do not provide enough information to answer this question."))
                .andExpect(jsonPath("$.sources").isEmpty());

        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void excludesChunksFromDocumentsThatAreNotReady() throws Exception {
        createDocument(owner, "processing.txt", "Content that is not ready.", DocumentStatus.PROCESSING);
        when(embeddingModel.embed("What responsibilities are documented?"))
                .thenReturn(queryVector());

        mockMvc.perform(post("/api/v1/rag/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"What responsibilities are documented?\"}")
                        .with(bearer(token(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(
                        "The available documents do not provide enough information to answer this question."))
                .andExpect(jsonPath("$.sources").isEmpty());

        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void sanitizesChatProviderFailuresAtTheApiBoundary() throws Exception {
        createReadyDocument(owner, "owner-policy.txt", "Owner-only retention policy passage.");
        when(embeddingModel.embed("What responsibilities are documented?"))
                .thenReturn(queryVector());
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(new IllegalStateException("provider-secret-details"));

        String response = mockMvc.perform(post("/api/v1/rag/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"What responsibilities are documented?\"}")
                        .with(bearer(token(owner))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Question answering is temporarily unavailable"))
                .andExpect(jsonPath("$.details").isEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(response).doesNotContain("provider-secret-details");
    }

    @Test
    void requiresAuthenticationAndRejectsBlankOrOversizedQuestions() throws Exception {
        mockMvc.perform(post("/api/v1/rag/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"valid question\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/rag/ask")
                        .header("Authorization", "Bearer invalid-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"valid question\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/rag/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"   \"}")
                        .with(bearer(token(owner))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/rag/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("question", "q".repeat(2001))))
                        .with(bearer(token(owner))))
                .andExpect(status().isBadRequest());
    }

    private Document createReadyDocument(User documentOwner, String filename, String text) {
        return createDocument(documentOwner, filename, text, DocumentStatus.READY);
    }

    private Document createDocument(
            User documentOwner,
            String filename,
            String text,
            DocumentStatus status) {
        Document document = new Document(documentOwner, filename, "text/plain", UUID.randomUUID().toString(), text.length());
        if (status == DocumentStatus.READY) {
            document.completeProcessing(Instant.now());
        } else {
            document.startProcessing(Instant.now());
        }
        document = documentRepository.saveAndFlush(document);

        Map<String, Object> metadata = Map.of(
                "ownerId", documentOwner.getId().toString(),
                "documentId", document.getId().toString(),
                "documentName", filename,
                "chunkIndex", 0,
                "documentStatus", status.name(),
                "pageNumber", 1,
                "section", "Policy");
        TextChunk chunk = new TextChunk(document.getId(), 0, text, metadata);
        chunkWriter.saveBatch(List.of(new EmbeddedTextChunk(chunk, queryVector())));
        return document;
    }

    private ChatResponse chatResponse(String answer) {
        AssistantMessage assistantMessage = mock(AssistantMessage.class);
        when(assistantMessage.getText()).thenReturn(answer);
        Generation generation = mock(Generation.class);
        when(generation.getOutput()).thenReturn(assistantMessage);
        ChatResponse response = mock(ChatResponse.class);
        when(response.getResult()).thenReturn(generation);
        return response;
    }

    private float[] queryVector() {
        float[] vector = new float[SpringAiEmbeddingService.VECTOR_DIMENSIONS];
        vector[0] = 1;
        return vector;
    }

    private String token(User user) {
        return token(user, "ROLE_USER");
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
}
