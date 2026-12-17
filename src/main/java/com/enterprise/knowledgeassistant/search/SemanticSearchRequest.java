package com.enterprise.knowledgeassistant.search;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SemanticSearchRequest(
        @NotBlank @Size(max = 4000) String query,
        @Min(1) Integer topK,
        @DecimalMin("0.0") @DecimalMax("1.0") Double similarityThreshold,
        @Min(1) Integer pageNumber,
        @Size(max = 120) @Pattern(regexp = "^[\\p{L}\\p{N} _.-]*$")
        String section) {
}
