package com.enterprise.knowledgeassistant.ingestion;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentChunkerTest {

    private final DocumentChunker chunker = new DocumentChunker(
            new IngestionProperties(100, 20, 8, Path.of(".")),
            new DocumentTextNormalizer());

    @Test
    void splitsAtParagraphBoundariesAndPreservesMetadata() {
        UUID documentId = UUID.randomUUID();
        String text = "First paragraph. ".repeat(5) + "\n\n" + "Second paragraph. ".repeat(5);

        List<TextChunk> chunks = chunker.chunk(documentId, List.of(
                new ExtractedTextSegment(text, 3, "Overview")));

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allSatisfy(chunk -> {
            assertThat(chunk.documentId()).isEqualTo(documentId);
            assertThat(chunk.content()).isNotBlank().hasSizeLessThanOrEqualTo(100);
            assertThat(chunk.metadata()).containsEntry("pageNumber", 3)
                    .containsEntry("section", "Overview");
        });
        assertThat(chunks).extracting(TextChunk::chunkIndex).containsExactly(0, 1, 2);
    }

    @Test
    void addsConfiguredOverlapWithoutEmptyChunks() {
        String text = "repeated-word ".repeat(40);

        List<TextChunk> chunks = chunker.chunk(
                UUID.randomUUID(), List.of(new ExtractedTextSegment(text, null, null)));

        assertThat(chunks).hasSizeGreaterThan(2);
        for (int index = 0; index < chunks.size(); index++) {
            assertThat(chunks.get(index).content()).isNotBlank();
            if (index > 0) {
                assertThat(sharedPrefixLength(chunks.get(index - 1).content(), chunks.get(index).content()))
                        .isGreaterThan(0);
            }
        }
    }

    @Test
    void returnsNoChunksForWhitespaceOnlySegments() {
        assertThat(chunker.chunk(
                UUID.randomUUID(), List.of(new ExtractedTextSegment(" \n \t ", null, null))))
                .isEmpty();
    }

    private int sharedPrefixLength(String previous, String current) {
        int maximum = Math.min(previous.length(), current.length());
        for (int length = maximum; length > 0; length--) {
            if (previous.endsWith(current.substring(0, length))) {
                return length;
            }
        }
        return 0;
    }
}
