package com.enterprise.knowledgeassistant.rag;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.rag")
public record RagProperties(int maxContextCharacters) {

    public RagProperties {
        if (maxContextCharacters < 100 || maxContextCharacters > 1_000_000) {
            throw new IllegalArgumentException("RAG context limit must be from 100 to 1000000 characters");
        }
    }
}
