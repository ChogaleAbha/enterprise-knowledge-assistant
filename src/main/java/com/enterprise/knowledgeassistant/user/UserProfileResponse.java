package com.enterprise.knowledgeassistant.user;

import java.time.Instant;
import java.util.UUID;

public record UserProfileResponse(
        UUID id,
        String name,
        String email,
        String role,
        Instant createdAt) {

    static UserProfileResponse from(User user) {
        return new UserProfileResponse(user.getId(), user.getDisplayName(), user.getEmail(),
                user.getRole().name(), user.getCreatedAt());
    }
}
