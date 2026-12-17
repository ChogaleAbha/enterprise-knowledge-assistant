package com.enterprise.knowledgeassistant.document;

import java.time.Instant;
import java.util.UUID;

public record DocumentDetailResponse(
        UUID id,
        UUID ownerId,
        String originalFilename,
        String contentType,
        long fileSizeBytes,
        Instant uploadedAt,
        DocumentStatus processingStatus,
        String processingError,
        Instant processingStartedAt,
        Instant processingCompletedAt) {

    static DocumentDetailResponse from(Document document) {
        return new DocumentDetailResponse(
                document.getId(),
                document.getOwner().getId(),
                document.getOriginalFilename(),
                document.getContentType(),
                document.getFileSizeBytes(),
                document.getCreatedAt(),
                document.getStatus(),
                document.getProcessingError(),
                document.getProcessingStartedAt(),
                document.getProcessingCompletedAt());
    }
}
