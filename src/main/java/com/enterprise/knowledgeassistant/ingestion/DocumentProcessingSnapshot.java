package com.enterprise.knowledgeassistant.ingestion;

import java.time.Instant;
import java.util.UUID;

import com.enterprise.knowledgeassistant.document.DocumentStatus;

public record DocumentProcessingSnapshot(
        UUID documentId,
        DocumentStatus status,
        Instant processingStartedAt,
        Instant processingCompletedAt,
        String processingError) {
}
