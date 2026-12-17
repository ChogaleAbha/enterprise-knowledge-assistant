package com.enterprise.knowledgeassistant.rag;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.enterprise.knowledgeassistant.search.SearchResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RagContextBuilderTest {

    @Test
    void preservesSourceOrderAndMetadataWhileRemovingDuplicatePassages() {
        UUID firstDocumentId = UUID.randomUUID();
        UUID secondDocumentId = UUID.randomUUID();
        RagContextBuilder builder = new RagContextBuilder(new ObjectMapper(), new RagProperties(12_000));

        RagContext context = builder.build(List.of(
                result(firstDocumentId, "first.pdf", 4, "Key policy text.", 5, "Policy", 0.9),
                result(secondDocumentId, "duplicate.pdf", 1, " KEY   POLICY TEXT. ", 2, null, 0.8),
                result(secondDocumentId, "second.pdf", 7, "Another passage.", null, "Other", 0.7)));

        assertThat(context.sources()).hasSize(2);
        assertThat(context.sources().get(0).sourceId()).isEqualTo("S1");
        assertThat(context.sources().get(0).documentId()).isEqualTo(firstDocumentId);
        assertThat(context.sources().get(0).chunkIndex()).isEqualTo(4);
        assertThat(context.sources().get(0).pageNumber()).isEqualTo(5);
        assertThat(context.sources().get(0).section()).isEqualTo("Policy");
        assertThat(context.sources().get(1).sourceId()).isEqualTo("S2");
        assertThat(context.serializedContext()).contains("first.pdf", "second.pdf")
                .doesNotContain("duplicate.pdf");
    }

    @Test
    void enforcesSerializedContextLimitAndHandlesEmptyResults() {
        RagContextBuilder builder = new RagContextBuilder(new ObjectMapper(), new RagProperties(300));
        RagContext context = builder.build(List.of(
                result(UUID.randomUUID(), "large.txt", 0, "x".repeat(500), null, null, 0.9),
                result(UUID.randomUUID(), "small.txt", 1, "Short passage.", null, null, 0.8)));

        assertThat(context.serializedContext().length()).isLessThanOrEqualTo(300);
        assertThat(context.sources()).hasSize(1);
        assertThat(context.sources().getFirst().sourceId()).isEqualTo("S1");
        assertThat(context.sources().getFirst().documentName()).isEqualTo("small.txt");

        RagContext empty = builder.build(List.of());
        assertThat(empty.isEmpty()).isTrue();
        assertThat(empty.serializedContext()).isEqualTo("[]");
    }

    private SearchResult result(
            UUID documentId,
            String documentName,
            int chunkIndex,
            String text,
            Integer pageNumber,
            String section,
            double score) {
        return new SearchResult(documentId, documentName, chunkIndex, text, score, pageNumber, section);
    }
}
