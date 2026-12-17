package com.enterprise.knowledgeassistant.search;

import java.util.List;

public record SemanticSearchResponse(List<SearchResult> results, String message) {
    public SemanticSearchResponse {
        results = List.copyOf(results);
    }
}
