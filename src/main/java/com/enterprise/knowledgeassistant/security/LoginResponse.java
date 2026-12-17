package com.enterprise.knowledgeassistant.security;

import java.time.Instant;

public record LoginResponse(
        String tokenType,
        String accessToken,
        long expiresInSeconds,
        Instant expiresAt) {

    static LoginResponse from(JwtService.AccessToken token) {
        return new LoginResponse("Bearer", token.value(), token.expiresInSeconds(), token.expiresAt());
    }
}
