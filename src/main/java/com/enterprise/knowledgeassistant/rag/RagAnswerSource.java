package com.enterprise.knowledgeassistant.rag;

import java.util.UUID;

public record RagAnswerSource(
        String sourceId,
        UUID documentId,
        String documentName,
        UUID chunkId,
        int chunkIndex,
        Integer pageNumber,
        String section,
        Double relevanceScore,
        String excerpt) {

    static RagAnswerSource from(RagContextSource source) {
        return new RagAnswerSource(
                source.sourceId(),
                source.documentId(),
                source.documentName(),
                source.chunkId(),
                source.chunkIndex(),
                source.pageNumber(),
                source.section(),
                source.relevanceScore(),
                source.excerpt());
    }
}
