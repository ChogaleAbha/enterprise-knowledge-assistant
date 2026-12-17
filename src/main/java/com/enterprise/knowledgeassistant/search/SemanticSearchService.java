package com.enterprise.knowledgeassistant.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
public class SemanticSearchService {

    private static final Logger log = LoggerFactory.getLogger(SemanticSearchService.class);
    private static final String NO_RESULTS_MESSAGE = "No relevant content found.";
    private static final String SECTION_FILTER_PATTERN = "^[\\p{L}\\p{N} _.-]{1,120}$";

    private final ObjectProvider<VectorStore> vectorStores;
    private final SearchProperties properties;

    public SemanticSearchService(ObjectProvider<VectorStore> vectorStores, SearchProperties properties) {
        this.vectorStores = vectorStores;
        this.properties = properties;
    }

    public SemanticSearchResponse search(
            UUID requesterId,
            boolean administrator,
            SemanticSearchRequest request) {
        String query = request.query().strip();
        validate(query, request);

        VectorStore vectorStore = vectorStores.getIfAvailable();
        if (vectorStore == null) {
            throw new SearchProviderUnavailableException();
        }

        int topK = request.topK() == null ? properties.defaultTopK() : request.topK();
        double threshold = request.similarityThreshold() == null
                ? properties.defaultSimilarityThreshold()
                : request.similarityThreshold();
        SearchRequest searchRequest = SearchRequest.builder()
                .query(query)
                .topK(topK)
                .similarityThreshold(threshold)
                .filterExpression(filter(requesterId, administrator, request))
                .build();

        try {
            List<Document> documents = vectorStore.similaritySearch(searchRequest);
            List<SearchResult> results = documents == null
                    ? List.of()
                    : documents.stream().map(this::toResult).toList();
            return new SemanticSearchResponse(results, results.isEmpty() ? NO_RESULTS_MESSAGE : null);
        } catch (DataAccessException exception) {
            log.error("Semantic search database request failed for user {}", requesterId, exception);
            throw new SearchProviderUnavailableException(exception);
        } catch (RuntimeException exception) {
            if (exception instanceof SearchProviderUnavailableException) {
                throw exception;
            }
            log.error("Semantic search provider request failed for user {}", requesterId, exception);
            throw new SearchProviderUnavailableException(exception);
        }
    }

    private void validate(String query, SemanticSearchRequest request) {
        if (query.length() < properties.minQueryLength() || query.length() > properties.maxQueryLength()) {
            throw new InvalidSearchRequestException("Query length is outside the permitted range");
        }
        if (request.topK() != null && request.topK() > properties.maxTopK()) {
            throw new InvalidSearchRequestException("topK exceeds the configured maximum");
        }
        if (request.similarityThreshold() != null
                && (request.similarityThreshold() < 0 || request.similarityThreshold() > 1)) {
            throw new InvalidSearchRequestException("Similarity threshold must be between 0 and 1");
        }
        if (request.pageNumber() != null && request.pageNumber() < 1) {
            throw new InvalidSearchRequestException("Page number must be positive");
        }
        if (request.section() != null && !request.section().matches(SECTION_FILTER_PATTERN)) {
            throw new InvalidSearchRequestException("Section filter contains unsupported characters");
        }
    }

    private Filter.Expression filter(
            UUID requesterId,
            boolean administrator,
            SemanticSearchRequest request) {
        List<Filter.Expression> filters = new ArrayList<>();
        if (!administrator) {
            filters.add(equalsFilter("ownerId", requesterId.toString()));
        }
        filters.add(equalsFilter("documentStatus", "READY"));
        if (request.pageNumber() != null) {
            filters.add(equalsFilter("pageNumber", request.pageNumber()));
        }
        if (request.section() != null && !request.section().isBlank()) {
            filters.add(equalsFilter("section", request.section()));
        }

        Filter.Expression combined = filters.getFirst();
        for (int index = 1; index < filters.size(); index++) {
            combined = new Filter.Expression(Filter.ExpressionType.AND, combined, filters.get(index));
        }
        return combined;
    }

    private Filter.Expression equalsFilter(String key, Object value) {
        return new Filter.Expression(
                Filter.ExpressionType.EQ,
                new Filter.Key(key),
                new Filter.Value(value));
    }

    private SearchResult toResult(Document document) {
        Map<String, Object> metadata = document.getMetadata();
        return new SearchResult(
                UUID.fromString(document.getId()),
                UUID.fromString(requiredString(metadata, "documentId")),
                requiredString(metadata, "documentName"),
                requiredInteger(metadata, "chunkIndex"),
                document.getText(),
                document.getScore(),
                optionalInteger(metadata, "pageNumber"),
                optionalString(metadata, "section"));
    }

    private String requiredString(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        if (!(value instanceof String stringValue) || stringValue.isBlank()) {
            throw new IllegalStateException("Search result is missing required source metadata");
        }
        return stringValue;
    }

    private int requiredInteger(Map<String, Object> metadata, String key) {
        Integer value = optionalInteger(metadata, key);
        if (value == null) {
            throw new IllegalStateException("Search result is missing required source metadata");
        }
        return value;
    }

    private Integer optionalInteger(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        return value instanceof Number number ? number.intValue() : null;
    }

    private String optionalString(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        return value instanceof String stringValue ? stringValue : null;
    }
}
