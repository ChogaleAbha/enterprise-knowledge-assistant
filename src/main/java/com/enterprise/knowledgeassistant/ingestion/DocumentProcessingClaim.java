package com.enterprise.knowledgeassistant.ingestion;

import java.util.UUID;
import java.time.Instant;

import com.enterprise.knowledgeassistant.document.DocumentStatus;

public record DocumentProcessingClaim(
        UUID documentId,
        UUID ownerId,
        String documentName,
        String storageKey,
        String contentType,
        DocumentStatus status,
        Instant processingStartedAt,
        Instant processingCompletedAt,
        String processingError,
        boolean processingRequired,
        boolean alreadyCompleted) {
}
