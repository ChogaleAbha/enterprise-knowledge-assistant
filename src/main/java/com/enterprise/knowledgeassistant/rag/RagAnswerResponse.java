package com.enterprise.knowledgeassistant.rag;

import java.util.List;

public record RagAnswerResponse(String question, String answer, List<RagAnswerSource> sources) {

    public RagAnswerResponse {
        sources = List.copyOf(sources);
    }
}
