package com.enterprise.knowledgeassistant.search;

import java.util.UUID;

public record SearchResult(
        UUID chunkId,
        UUID documentId,
        String documentName,
        int chunkIndex,
        String text,
        Double similarityScore,
        Integer pageNumber,
        String section) {

    public SearchResult(
            UUID documentId,
            String documentName,
            int chunkIndex,
            String text,
            Double similarityScore,
            Integer pageNumber,
            String section) {
        this(null, documentId, documentName, chunkIndex, text, similarityScore, pageNumber, section);
    }
}
