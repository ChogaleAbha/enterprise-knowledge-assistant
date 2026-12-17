package com.enterprise.knowledgeassistant.rag;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RagQuestionRequest(
        @NotBlank @Size(max = 2000) String question) {
}
