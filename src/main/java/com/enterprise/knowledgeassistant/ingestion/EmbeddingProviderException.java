package com.enterprise.knowledgeassistant.ingestion;

public class EmbeddingProviderException extends DocumentProcessingException {

    public EmbeddingProviderException(String safeMessage, Throwable cause) {
        super(safeMessage, cause);
    }
}
