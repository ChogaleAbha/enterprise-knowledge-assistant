package com.enterprise.knowledgeassistant.ingestion;

import java.time.Instant;
import java.util.UUID;

import com.enterprise.knowledgeassistant.document.DocumentStatus;

public record DocumentProcessingResponse(
        UUID documentId,
        DocumentStatus status,
        int chunksProcessed,
        Instant processingStartedAt,
        Instant processingCompletedAt,
        String processingError,
        boolean alreadyCompleted,
        boolean alreadyInProgress) {
}
