package com.enterprise.knowledgeassistant.document;

import java.time.Instant;
import java.util.UUID;

public record DocumentSummaryResponse(
        UUID id,
        String originalFilename,
        long fileSizeBytes,
        Instant uploadedAt,
        DocumentStatus processingStatus) {

    static DocumentSummaryResponse from(Document document) {
        return new DocumentSummaryResponse(
                document.getId(),
                document.getOriginalFilename(),
                document.getFileSizeBytes(),
                document.getCreatedAt(),
                document.getStatus());
    }
}
