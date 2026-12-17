package com.enterprise.knowledgeassistant;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.enterprise.knowledgeassistant.security.JwtProperties;
import com.enterprise.knowledgeassistant.user.User;
import com.enterprise.knowledgeassistant.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@Import(AuthIntegrationTest.AdminProbeConfiguration.class)
class AuthIntegrationTest {

    private static final String EMAIL = "person@example.com";
    private static final String PASSWORD = "correct-horse-battery";

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("pgvector/pgvector:pg16")
                    .withDatabaseName("auth_test")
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

    @DynamicPropertySource
    static void configureDataSource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @BeforeEach
    void clearUsers() {
        userRepository.deleteAll();
    }

    @Test
    void registrationLoginAndProfileUseNormalizedEmailAndHashedPassword() throws Exception {
        mockMvc.perform(registerRequest("Example Person", " Person@Example.com ", PASSWORD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        User user = userRepository.findByEmail(EMAIL).orElseThrow();
        assertThat(user.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(user.getPasswordHash()).startsWith("$2");

        JsonNode login = objectMapper.readTree(mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                new LoginBody("PERSON@EXAMPLE.COM", PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").isNumber())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn().getResponse().getContentAsByteArray());

        mockMvc.perform(get("/api/v1/users/me")
                        .header("Authorization", "Bearer " + login.get("accessToken").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId().toString()))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void duplicateEmailIsCaseInsensitiveAndReturnsConflict() throws Exception {
        mockMvc.perform(registerRequest("Example Person", EMAIL, PASSWORD)).andExpect(status().isCreated());

        mockMvc.perform(registerRequest("Example Person", "PERSON@EXAMPLE.COM", PASSWORD))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("An account with this email already exists"));
    }

    @Test
    void invalidRegistrationDataReturnsValidationErrors() throws Exception {
        mockMvc.perform(registerRequest(" ", "not-an-email", "short"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.details").isArray());

        assertThat(userRepository.count()).isZero();
    }

    @Test
    void invalidCredentialsDoNotRevealWhetherEmailExists() throws Exception {
        mockMvc.perform(registerRequest("Example Person", EMAIL, PASSWORD)).andExpect(status().isCreated());

        String knownEmailError = mockMvc.perform(loginRequest(EMAIL, "wrong-password"))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String unknownEmailError = mockMvc.perform(loginRequest("unknown@example.com", "wrong-password"))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readTree(knownEmailError).get("message").asText())
                .isEqualTo(objectMapper.readTree(unknownEmailError).get("message").asText());
    }

    @Test
    void protectedApisRejectMissingMalformedAndExpiredTokens() throws Exception {
        mockMvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication is required"));
        mockMvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(registerRequest("Example Person", EMAIL, PASSWORD)).andExpect(status().isCreated());
        User user = userRepository.findByEmail(EMAIL).orElseThrow();
        String expiredToken = token(user.getId(), "ROLE_USER", Instant.now().minusSeconds(1));

        mockMvc.perform(get("/api/v1/users/me").with(bearer(expiredToken)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void methodAuthorizationDistinguishesUserAndAdminRoles() throws Exception {
        mockMvc.perform(get("/api/v1/test/admin").with(bearer(
                        token(UUID.randomUUID(), "ROLE_USER", Instant.now().plusSeconds(300)))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access is denied"));

        mockMvc.perform(get("/api/v1/test/admin").with(bearer(
                        token(UUID.randomUUID(), "ROLE_ADMIN", Instant.now().plusSeconds(300)))))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string("admin"));
    }

    @Test
    void migrationAddsNormalizedEmailUniquenessIndex() {
        String indexDefinition = jdbcTemplate.queryForObject("""
                SELECT indexdef
                FROM pg_indexes
                WHERE schemaname = 'public'
                  AND indexname = 'uq_users_email_normalized'
                """, String.class);
        assertThat(indexDefinition).contains("lower(btrim");
    }

    private MockHttpServletRequestBuilder registerRequest(String name, String email, String password)
            throws Exception {
        return post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(new RegisterBody(name, email, password)));
    }

    private MockHttpServletRequestBuilder loginRequest(String email, String password) throws Exception {
        return post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(new LoginBody(email, password)));
    }

    private String token(UUID userId, String role, Instant expiresAt) {
        Instant issuedAt = expiresAt.minusSeconds(600);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .subject(userId.toString())
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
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

    private record RegisterBody(String name, String email, String password) {
    }

    private record LoginBody(String email, String password) {
    }

    @TestConfiguration
    static class AdminProbeConfiguration {

        @Bean
        AdminProbeController adminProbeController() {
            return new AdminProbeController();
        }
    }

    @RestController
    static class AdminProbeController {

        @GetMapping("/api/v1/test/admin")
        @PreAuthorize("hasRole('ADMIN')")
        String adminOnly() {
            return "admin";
        }
    }
}
