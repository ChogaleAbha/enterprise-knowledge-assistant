package com.enterprise.knowledgeassistant.search;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.search")
public record SearchProperties(
        int defaultTopK,
        int maxTopK,
        int minQueryLength,
        int maxQueryLength,
        double defaultSimilarityThreshold) {

    public SearchProperties {
        if (defaultTopK < 1 || maxTopK < defaultTopK) {
            throw new IllegalArgumentException("Search top-K settings are invalid");
        }
        if (minQueryLength < 1 || maxQueryLength < minQueryLength) {
            throw new IllegalArgumentException("Search query length settings are invalid");
        }
        if (defaultSimilarityThreshold < 0 || defaultSimilarityThreshold > 1) {
            throw new IllegalArgumentException("Search similarity threshold must be between 0 and 1");
        }
    }
}
