package com.enterprise.knowledgeassistant.search;

public class SearchProviderUnavailableException extends RuntimeException {

    public SearchProviderUnavailableException() {
        super("Semantic search is not configured");
    }

    public SearchProviderUnavailableException(Throwable cause) {
        super("Semantic search provider request failed", cause);
    }
}
