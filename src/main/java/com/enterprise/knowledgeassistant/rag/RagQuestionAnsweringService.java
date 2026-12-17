package com.enterprise.knowledgeassistant.rag;

import java.util.List;
import java.util.UUID;

import com.enterprise.knowledgeassistant.search.SearchProviderUnavailableException;
import com.enterprise.knowledgeassistant.search.SearchResult;
import com.enterprise.knowledgeassistant.search.SemanticSearchRequest;
import com.enterprise.knowledgeassistant.search.SemanticSearchResponse;
import com.enterprise.knowledgeassistant.search.SemanticSearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class RagQuestionAnsweringService {

    private static final Logger log = LoggerFactory.getLogger(RagQuestionAnsweringService.class);
    private static final String INSUFFICIENT_CONTEXT_ANSWER =
            "The available documents do not provide enough information to answer this question.";

    private final SemanticSearchService semanticSearchService;
    private final RagContextBuilder contextBuilder;
    private final GroundedAnswerPromptBuilder promptBuilder;
    private final ObjectProvider<ChatModel> chatModels;

    public RagQuestionAnsweringService(
            SemanticSearchService semanticSearchService,
            RagContextBuilder contextBuilder,
            GroundedAnswerPromptBuilder promptBuilder,
            ObjectProvider<ChatModel> chatModels) {
        this.semanticSearchService = semanticSearchService;
        this.contextBuilder = contextBuilder;
        this.promptBuilder = promptBuilder;
        this.chatModels = chatModels;
    }

    public RagAnswerResponse answer(UUID requesterId, String question) {
        String normalizedQuestion = question.strip();
        SemanticSearchResponse retrieval;
        try {
            retrieval = semanticSearchService.search(
                    requesterId,
                    false,
                    new SemanticSearchRequest(
                            normalizedQuestion,
                            null,
                            null,
                            null,
                            null));
        } catch (SearchProviderUnavailableException exception) {
            throw new RagProviderUnavailableException(exception);
        }

        List<SearchResult> results = retrieval.results();
        RagContext context = contextBuilder.build(results);
        if (context.isEmpty()) {
            return new RagAnswerResponse(normalizedQuestion, INSUFFICIENT_CONTEXT_ANSWER, List.of());
        }

        ChatModel chatModel = chatModels.getIfAvailable();
        if (chatModel == null) {
            log.warn("RAG chat model is not configured for user {}", requesterId);
            throw new RagProviderUnavailableException();
        }

        Prompt prompt = promptBuilder.build(normalizedQuestion, context);
        String answer;
        try {
            ChatResponse response = chatModel.call(prompt);
            answer = response == null || response.getResult() == null
                    || response.getResult().getOutput() == null
                    ? null
                    : response.getResult().getOutput().getText();
        } catch (RuntimeException exception) {
            log.error("RAG chat model request failed for user {} ({})",
                    requesterId, exception.getClass().getSimpleName());
            throw new RagProviderUnavailableException(exception);
        }

        if (answer == null || answer.isBlank()) {
            log.error("RAG chat model returned an empty answer for user {}", requesterId);
            throw new RagProviderUnavailableException();
        }

        List<RagAnswerSource> sources = context.sources().stream()
                .map(RagAnswerSource::from)
                .toList();
        return new RagAnswerResponse(normalizedQuestion, answer.strip(), sources);
    }
}
