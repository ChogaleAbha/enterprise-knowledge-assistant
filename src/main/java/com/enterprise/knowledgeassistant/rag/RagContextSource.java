package com.enterprise.knowledgeassistant.rag;

import java.util.UUID;

public record RagContextSource(
        String sourceId,
        UUID chunkId,
        UUID documentId,
        String documentName,
        int chunkIndex,
        Integer pageNumber,
        String section,
        Double relevanceScore,
        String excerpt) {
}
