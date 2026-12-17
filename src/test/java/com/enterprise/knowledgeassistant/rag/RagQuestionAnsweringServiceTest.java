package com.enterprise.knowledgeassistant.rag;

import java.util.List;
import java.util.UUID;

import com.enterprise.knowledgeassistant.search.SearchProviderUnavailableException;
import com.enterprise.knowledgeassistant.search.SearchResult;
import com.enterprise.knowledgeassistant.search.SemanticSearchRequest;
import com.enterprise.knowledgeassistant.search.SemanticSearchResponse;
import com.enterprise.knowledgeassistant.search.SemanticSearchService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RagQuestionAnsweringServiceTest {

    private final SemanticSearchService semanticSearch = mock();
    private final ObjectProvider<ChatModel> chatModels = mock();
    private final ChatModel chatModel = mock();
    private final ChatResponse chatResponse = mock();
    private final Generation generation = mock();
    private final AssistantMessage assistantMessage = mock();
    private final RagContextBuilder contextBuilder =
            new RagContextBuilder(new ObjectMapper(), new RagProperties(12_000));
    private final RagQuestionAnsweringService service = new RagQuestionAnsweringService(
            semanticSearch, contextBuilder, new GroundedAnswerPromptBuilder(), chatModels);

    @Test
    void answersWithOnlyOwnerScopedRetrievedContextAndReturnsItsSourceReferences() {
        UUID userId = UUID.randomUUID();
        SearchResult source = result(UUID.randomUUID(), userId, "Retention.pdf", "Keep records seven years.");
        when(semanticSearch.search(
                userId, false, new SemanticSearchRequest("How long to keep records?", null, null, null, null)))
                .thenReturn(new SemanticSearchResponse(List.of(source), null));
        when(chatModels.getIfAvailable()).thenReturn(chatModel);
        when(chatModel.call(any(Prompt.class))).thenReturn(chatResponse);
        when(chatResponse.getResult()).thenReturn(generation);
        when(generation.getOutput()).thenReturn(assistantMessage);
        when(assistantMessage.getText()).thenReturn("Keep records seven years [S1].");

        RagAnswerResponse response = service.answer(userId, " How long to keep records? ");

        assertThat(response.question()).isEqualTo("How long to keep records?");
        assertThat(response.answer()).isEqualTo("Keep records seven years [S1].");
        assertThat(response.sources()).singleElement().satisfies(reference -> {
            assertThat(reference.sourceId()).isEqualTo("S1");
            assertThat(reference.documentId()).isEqualTo(source.documentId());
            assertThat(reference.chunkId()).isEqualTo(source.chunkId());
            assertThat(reference.excerpt()).isEqualTo(source.text());
        });

        var requestCaptor = org.mockito.ArgumentCaptor.forClass(SemanticSearchRequest.class);
        verify(semanticSearch).search(org.mockito.ArgumentMatchers.eq(userId),
                org.mockito.ArgumentMatchers.eq(false), requestCaptor.capture());
        assertThat(requestCaptor.getValue().query()).isEqualTo("How long to keep records?");

        var promptCaptor = org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(promptCaptor.capture());
        assertThat(promptCaptor.getValue().getInstructions().get(1).getText())
                .contains("How long to keep records?", "Retention.pdf", "Keep records seven years.");
    }

    @Test
    void returnsInsufficientInformationWithoutInvokingChatWhenNoContextIsFound() {
        UUID userId = UUID.randomUUID();
        when(semanticSearch.search(
                userId, false, new SemanticSearchRequest("What is documented?", null, null, null, null)))
                .thenReturn(new SemanticSearchResponse(List.of(), "No relevant content found."));

        RagAnswerResponse response = service.answer(userId, "What is documented?");

        assertThat(response.answer()).contains("available documents do not provide enough information");
        assertThat(response.sources()).isEmpty();
        verify(chatModels, never()).getIfAvailable();
    }

    @Test
    void reportsMissingChatProviderOnlyWhenThereIsContextToAnswer() {
        UUID userId = UUID.randomUUID();
        when(semanticSearch.search(
                userId, false, new SemanticSearchRequest("What does policy say?", null, null, null, null)))
                .thenReturn(new SemanticSearchResponse(
                        List.of(result(UUID.randomUUID(), userId, "Policy.pdf", "Use least privilege.")), null));
        when(chatModels.getIfAvailable()).thenReturn(null);

        assertThatThrownBy(() -> service.answer(userId, "What does policy say?"))
                .isInstanceOf(RagProviderUnavailableException.class)
                .hasMessageContaining("not configured");
    }

    @Test
    void convertsSearchFailuresToSafeRagProviderFailures() {
        UUID userId = UUID.randomUUID();
        when(semanticSearch.search(
                userId, false, new SemanticSearchRequest("What does policy say?", null, null, null, null)))
                .thenThrow(new SearchProviderUnavailableException(new IllegalStateException("private details")));

        assertThatThrownBy(() -> service.answer(userId, "What does policy say?"))
                .isInstanceOf(RagProviderUnavailableException.class)
                .hasMessage("RAG answer provider request failed");
    }

    @Test
    void convertsChatModelFailuresToSafeRagProviderFailures() {
        UUID userId = UUID.randomUUID();
        when(semanticSearch.search(
                userId, false, new SemanticSearchRequest("What does policy say?", null, null, null, null)))
                .thenReturn(new SemanticSearchResponse(
                        List.of(result(UUID.randomUUID(), userId, "Policy.pdf", "Use least privilege.")), null));
        when(chatModels.getIfAvailable()).thenReturn(chatModel);
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("private provider response"));

        assertThatThrownBy(() -> service.answer(userId, "What does policy say?"))
                .isInstanceOf(RagProviderUnavailableException.class)
                .hasMessage("RAG answer provider request failed");
    }

    private SearchResult result(UUID chunkId, UUID documentId, String name, String text) {
        return new SearchResult(chunkId, documentId, name, 0, text, 0.9, 2, "Policy");
    }
}
