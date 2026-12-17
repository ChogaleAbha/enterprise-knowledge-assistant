package com.enterprise.knowledgeassistant.rag;

public class RagProviderUnavailableException extends RuntimeException {

    public RagProviderUnavailableException() {
        super("RAG answer provider is not configured or is unavailable");
    }

    public RagProviderUnavailableException(Throwable cause) {
        super("RAG answer provider request failed", cause);
    }
}
