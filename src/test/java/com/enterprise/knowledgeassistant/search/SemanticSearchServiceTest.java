package com.enterprise.knowledgeassistant.search;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;

class SemanticSearchServiceTest {

    private final ObjectProvider<VectorStore> vectorStores = mock();
    private final VectorStore vectorStore = mock();
    private final SemanticSearchService service = new SemanticSearchService(
            vectorStores, new SearchProperties(5, 20, 3, 2000, 0.55));

    @BeforeEach
    void setUp() {
        when(vectorStores.getIfAvailable()).thenReturn(vectorStore);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
    }

    @Test
    void appliesDatabaseOwnerAndReadyFiltersAndConfiguredDefaults() {
        UUID userId = UUID.randomUUID();

        SemanticSearchResponse response = service.search(
                userId, false, new SemanticSearchRequest("retention rules", null, null, null, null));

        ArgumentCaptor<SearchRequest> requestCaptor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(requestCaptor.capture());
        SearchRequest searchRequest = requestCaptor.getValue();
        assertThat(searchRequest.getTopK()).isEqualTo(5);
        assertThat(searchRequest.getSimilarityThreshold()).isEqualTo(0.55);
        assertThat(searchRequest.getFilterExpression().toString()).contains(userId.toString(), "ownerId", "READY");
        assertThat(response.results()).isEmpty();
        assertThat(response.message()).isEqualTo("No relevant content found.");
    }

    @Test
    void administratorSearchesAllReadyDocumentsAndAcceptsOptionalFilters() {
        SemanticSearchRequest request = new SemanticSearchRequest("retention rules", 8, 0.7, 2, "Policy");

        service.search(UUID.randomUUID(), true, request);

        ArgumentCaptor<SearchRequest> requestCaptor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(requestCaptor.capture());
        SearchRequest searchRequest = requestCaptor.getValue();
        assertThat(searchRequest.getTopK()).isEqualTo(8);
        assertThat(searchRequest.getSimilarityThreshold()).isEqualTo(0.7);
        assertThat(searchRequest.getFilterExpression().toString())
                .contains("documentStatus", "READY", "pageNumber", "2", "section", "Policy")
                .doesNotContain("ownerId");
    }

    @Test
    void rejectsQueriesOutsideConfiguredLimitsBeforeRetrieval() {
        assertThatThrownBy(() -> service.search(
                UUID.randomUUID(), false, new SemanticSearchRequest("no", null, null, null, null)))
                .isInstanceOf(InvalidSearchRequestException.class);
        assertThatThrownBy(() -> service.search(
                UUID.randomUUID(), false, new SemanticSearchRequest("valid query", 21, null, null, null)))
                .isInstanceOf(InvalidSearchRequestException.class);
        assertThatThrownBy(() -> service.search(
                UUID.randomUUID(), false, new SemanticSearchRequest("valid query", null, null, null, "\"")))
                .isInstanceOf(InvalidSearchRequestException.class);
        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class));
    }

    @Test
    void reportsUnavailableVectorStoreInsteadOfReturningAnEmptySuccess() {
        when(vectorStores.getIfAvailable()).thenReturn(null);

        assertThatThrownBy(() -> service.search(
                UUID.randomUUID(), false, new SemanticSearchRequest("valid query", null, null, null, null)))
                .isInstanceOf(SearchProviderUnavailableException.class);
    }
}
