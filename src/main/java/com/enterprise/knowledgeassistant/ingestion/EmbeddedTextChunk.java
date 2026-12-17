package com.enterprise.knowledgeassistant.ingestion;

public record EmbeddedTextChunk(TextChunk chunk, float[] embedding) {
}
