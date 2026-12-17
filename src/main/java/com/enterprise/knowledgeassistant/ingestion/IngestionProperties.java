package com.enterprise.knowledgeassistant.ingestion;

import java.nio.file.Path;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.ingestion")
public record IngestionProperties(
        int chunkSize,
        int chunkOverlap,
        int embeddingBatchSize,
        @NotNull Path tempDirectory) {

    public IngestionProperties {
        if (chunkSize < 100 || chunkSize > 100_000) {
            throw new IllegalArgumentException("Ingestion chunk size must be from 100 to 100000 characters");
        }
        if (chunkOverlap < 0 || chunkOverlap >= chunkSize) {
            throw new IllegalArgumentException("Ingestion chunk overlap must be smaller than chunk size");
        }
        if (embeddingBatchSize < 1 || embeddingBatchSize > 2_048) {
            throw new IllegalArgumentException("Embedding batch size must be from 1 to 2048");
        }
    }

    public int segmentBufferSize() {
        return Math.max(chunkSize * 8, chunkSize);
    }
}
