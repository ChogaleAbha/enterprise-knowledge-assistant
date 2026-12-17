package com.enterprise.knowledgeassistant;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import com.enterprise.knowledgeassistant.security.JwtProperties;
import com.enterprise.knowledgeassistant.user.User;
import com.enterprise.knowledgeassistant.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.mock.web.MockMultipartFile;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class DocumentIntegrationTest {

    private static final Path STORAGE_DIRECTORY = createStorageDirectory();

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("pgvector/pgvector:pg16")
                    .withDatabaseName("documents_test")
                    .withUsername("test_user")
                    .withPassword("test_password");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private User owner;
    private User otherUser;
    private User administrator;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("app.documents.storage-directory", STORAGE_DIRECTORY::toString);
        registry.add("app.documents.max-file-size", () -> "1KB");
    }

    @BeforeEach
    void setUp() throws IOException {
        jdbcTemplate.update("DELETE FROM document_chunks");
        jdbcTemplate.update("DELETE FROM documents");
        userRepository.deleteAll();
        clearStorage();

        owner = createUser("owner@example.com");
        otherUser = createUser("other@example.com");
        administrator = createUser("admin@example.com");
    }

    @AfterEach
    void tearDown() throws IOException {
        clearStorage();
    }

    @Test
    void uploadListsDownloadsAndDeletesOnlyWithinAuthorizedScope() throws Exception {
        MockMultipartFile file = textFile("strategy.txt", "confidential strategy");
        JsonNode uploaded = objectMapper.readTree(mockMvc.perform(multipart("/api/v1/documents")
                        .file(file)
                        .with(bearer(token(owner, "ROLE_USER"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.originalFilename").value("strategy.txt"))
                .andExpect(jsonPath("$.processingStatus").value("UPLOADED"))
                .andExpect(jsonPath("$.storageKey").doesNotExist())
                .andReturn().getResponse().getContentAsByteArray());
        UUID documentId = UUID.fromString(uploaded.get("id").asText());
        String storageKey = jdbcTemplate.queryForObject(
                "SELECT storage_key FROM documents WHERE id = ?", String.class, documentId);
        assertThat(STORAGE_DIRECTORY.resolve(storageKey)).exists();

        mockMvc.perform(get("/api/v1/documents").with(bearer(token(owner, "ROLE_USER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(documentId.toString()));
        mockMvc.perform(get("/api/v1/documents").with(bearer(token(otherUser, "ROLE_USER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());

        mockMvc.perform(get("/api/v1/documents/{id}", documentId)
                        .with(bearer(token(otherUser, "ROLE_USER"))))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/documents/{id}", documentId)
                        .with(bearer(token(administrator, "ROLE_ADMIN"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/documents/{id}/download", documentId)
                        .with(bearer(token(owner, "ROLE_USER"))))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString(
                        "filename*=UTF-8''strategy.txt")))
                .andExpect(content().contentType("text/plain"))
                .andExpect(content().string("confidential strategy"));

        mockMvc.perform(delete("/api/v1/documents/{id}", documentId)
                        .with(bearer(token(owner, "ROLE_USER"))))
                .andExpect(status().isNoContent());
        assertThat(STORAGE_DIRECTORY.resolve(storageKey)).doesNotExist();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM documents WHERE id = ?", Integer.class, documentId)).isZero();
        mockMvc.perform(get("/api/v1/documents/{id}", documentId)
                        .with(bearer(token(owner, "ROLE_USER"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsMissingAuthenticationUnsupportedTypesAndOversizedFiles() throws Exception {
        mockMvc.perform(multipart("/api/v1/documents").file(textFile("notes.txt", "notes")))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(multipart("/api/v1/documents")
                        .file(new MockMultipartFile("file", "notes.txt", "application/pdf", "notes".getBytes()))
                        .with(bearer(token(owner, "ROLE_USER"))))
                .andExpect(status().isUnsupportedMediaType());

        mockMvc.perform(multipart("/api/v1/documents")
                        .file(textFile("large.txt", "x".repeat(1025)))
                        .with(bearer(token(owner, "ROLE_USER"))))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void validatesPaginationAndHidesDocumentsForNonOwners() throws Exception {
        JsonNode uploaded = objectMapper.readTree(mockMvc.perform(multipart("/api/v1/documents")
                        .file(textFile("notes.txt", "notes"))
                        .with(bearer(token(owner, "ROLE_USER"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsByteArray());
        UUID documentId = UUID.fromString(uploaded.get("id").asText());

        mockMvc.perform(get("/api/v1/documents")
                        .param("size", "101")
                        .with(bearer(token(owner, "ROLE_USER"))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/v1/documents/{id}", documentId)
                        .with(bearer(token(otherUser, "ROLE_USER"))))
                .andExpect(status().isNotFound());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM documents WHERE id = ?", Integer.class, documentId)).isEqualTo(1);
    }

    private User createUser(String email) {
        return userRepository.saveAndFlush(new User(email, "not-used", email));
    }

    private MockMultipartFile textFile(String name, String content) {
        return new MockMultipartFile(
                "file", name, "text/plain", content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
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

    private void clearStorage() throws IOException {
        Files.createDirectories(STORAGE_DIRECTORY);
        try (var paths = Files.walk(STORAGE_DIRECTORY)) {
            for (Path path : paths.filter(candidate -> !candidate.equals(STORAGE_DIRECTORY))
                    .sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static Path createStorageDirectory() {
        try {
            return Files.createTempDirectory("knowledge-assistant-documents-");
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
