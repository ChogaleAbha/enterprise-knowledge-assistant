package com.enterprise.knowledgeassistant.rag;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.enterprise.knowledgeassistant.search.SearchResult;
import org.springframework.stereotype.Component;

@Component
public class RagContextBuilder {

    private final ObjectMapper objectMapper;
    private final RagProperties properties;

    public RagContextBuilder(ObjectMapper objectMapper, RagProperties properties) {
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public RagContext build(List<SearchResult> results) {
        List<RagContextSource> selected = new ArrayList<>();
        Set<String> seenContent = new HashSet<>();

        for (SearchResult result : results) {
            if (result.text() == null || result.text().isBlank()) {
                continue;
            }

            String normalizedText = normalize(result.text());
            if (!seenContent.add(normalizedText)) {
                continue;
            }

            RagContextSource source = new RagContextSource(
                    "S" + (selected.size() + 1),
                    result.chunkId(),
                    result.documentId(),
                    result.documentName(),
                    result.chunkIndex(),
                    result.pageNumber(),
                    result.section(),
                    result.similarityScore(),
                    result.text());
            selected.add(source);

            if (serialize(selected).length() > properties.maxContextCharacters()) {
                selected.removeLast();
            }
        }

        return new RagContext(selected, serialize(selected));
    }

    private String normalize(String text) {
        return text.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private String serialize(List<RagContextSource> sources) {
        try {
            return objectMapper.writeValueAsString(sources);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize retrieved document context", exception);
        }
    }
}
