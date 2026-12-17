package com.enterprise.knowledgeassistant.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;

import com.enterprise.knowledgeassistant.user.UserRole;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    private static final String SECRET =
            Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());

    @Test
    void issuedTokenContainsSubjectRoleAndConfiguredExpiration() {
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        byte[] secretBytes = Base64.getDecoder().decode(SECRET);
        SecretKeySpec secretKey = new SecretKeySpec(secretBytes, "HmacSHA256");
        JwtProperties properties = new JwtProperties(SECRET, "test-issuer", Duration.ofMinutes(15));
        JwtService service = new JwtService(
                new NimbusJwtEncoder(new ImmutableSecret<>(secretKey)),
                properties,
                Clock.fixed(now, ZoneOffset.UTC));
        JwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();

        UUID userId = UUID.randomUUID();
        JwtService.AccessToken token = service.issue(userId, "person@example.com", UserRole.USER);
        Jwt decoded = decoder.decode(token.value());

        assertThat(decoded.getSubject()).isEqualTo(userId.toString());
        assertThat(decoded.getClaimAsString("email")).isEqualTo("person@example.com");
        assertThat(decoded.getClaimAsStringList("roles")).containsExactly("ROLE_USER");
        assertThat(decoded.getExpiresAt()).isEqualTo(now.plus(Duration.ofMinutes(15)));
        assertThat(token.expiresInSeconds()).isEqualTo(900);
    }
}
