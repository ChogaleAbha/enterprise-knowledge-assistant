package com.enterprise.knowledgeassistant.ingestion;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

@Component
public class DocumentChunker {

    private final IngestionProperties properties;
    private final DocumentTextNormalizer normalizer;

    public DocumentChunker(IngestionProperties properties, DocumentTextNormalizer normalizer) {
        this.properties = properties;
        this.normalizer = normalizer;
    }

    public List<TextChunk> chunk(UUID documentId, List<ExtractedTextSegment> segments) {
        List<TextChunk> chunks = new ArrayList<>();
        for (ExtractedTextSegment segment : segments) {
            String text = normalizer.normalize(segment.text());
            int start = 0;
            while (start < text.length()) {
                int end = Math.min(start + properties.chunkSize(), text.length());
                if (end < text.length()) {
                    end = findBoundary(text, start, end);
                }

                String content = text.substring(start, end).strip();
                if (!content.isEmpty()) {
                    Map<String, Object> metadata = new LinkedHashMap<>();
                    if (segment.pageNumber() != null) {
                        metadata.put("pageNumber", segment.pageNumber());
                    }
                    if (segment.section() != null && !segment.section().isBlank()) {
                        metadata.put("section", segment.section());
                    }
                    chunks.add(new TextChunk(documentId, chunks.size(), content, Map.copyOf(metadata)));
                }
                if (end >= text.length()) {
                    break;
                }

                int nextStart = Math.max(start + 1, end - properties.chunkOverlap());
                while (nextStart < end && !Character.isWhitespace(text.charAt(nextStart))) {
                    nextStart++;
                }
                while (nextStart < end && Character.isWhitespace(text.charAt(nextStart))) {
                    nextStart++;
                }
                start = nextStart;
            }
        }
        return List.copyOf(chunks);
    }

    private int findBoundary(String text, int start, int end) {
        int minimumBoundary = start + properties.chunkSize() / 2;
        int paragraphBoundary = text.lastIndexOf("\n\n", end);
        if (paragraphBoundary >= minimumBoundary) {
            return paragraphBoundary;
        }
        int lineBoundary = text.lastIndexOf('\n', end);
        if (lineBoundary >= minimumBoundary) {
            return lineBoundary;
        }
        int wordBoundary = text.lastIndexOf(' ', end);
        return wordBoundary >= minimumBoundary ? wordBoundary : end;
    }
}
