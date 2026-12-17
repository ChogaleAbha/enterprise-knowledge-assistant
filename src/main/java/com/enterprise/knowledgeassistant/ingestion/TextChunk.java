package com.enterprise.knowledgeassistant.ingestion;

import java.util.Map;
import java.util.UUID;

public record TextChunk(UUID documentId, int chunkIndex, String content, Map<String, Object> metadata) {
}
