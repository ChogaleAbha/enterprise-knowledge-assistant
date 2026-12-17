package com.enterprise.knowledgeassistant.ingestion;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.enterprise.knowledgeassistant.document.DocumentStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocumentProcessingServiceTest {

    private static final UUID DOCUMENT_ID = UUID.randomUUID();

    @Mock
    private DocumentProcessingStateService stateService;

    @Mock
    private DocumentTextExtractor textExtractor;

    @Mock
    private DocumentChunker chunker;

    @Mock
    private SpringAiEmbeddingService embeddingService;

    @Mock
    private DocumentChunkWriter chunkWriter;

    private DocumentProcessingService processingService;

    @BeforeEach
    void setUp() {
        processingService = new DocumentProcessingService(
                stateService,
                textExtractor,
                chunker,
                embeddingService,
                chunkWriter,
                new IngestionProperties(100, 20, 2, Path.of("target/tmp")));
    }

    @Test
    void failedEmbeddingCanBeRetriedWithoutLeavingDuplicateChunks() {
        UUID userId = UUID.randomUUID();
        DocumentProcessingClaim claim = claim(DocumentStatus.PROCESSING, true, false);
        TextChunk chunk = new TextChunk(DOCUMENT_ID, 0, "source text", java.util.Map.of());
        float[] vector = new float[SpringAiEmbeddingService.VECTOR_DIMENSIONS];
        when(stateService.claim(DOCUMENT_ID, userId, false)).thenReturn(claim, claim);
        when(textExtractor.extract(DOCUMENT_ID, "key.txt", "text/plain"))
                .thenReturn(List.of(new ExtractedTextSegment("source text", null, null)));
        when(chunker.chunk(eq(DOCUMENT_ID), anyList())).thenReturn(List.of(chunk));
        when(embeddingService.embed(List.of("source text")))
                .thenThrow(new EmbeddingProviderException("Embedding provider request failed", null))
                .thenReturn(List.of(vector));
        when(stateService.fail(DOCUMENT_ID, "Embedding provider request failed"))
                .thenReturn(snapshot(DocumentStatus.FAILED, "Embedding provider request failed"));
        when(stateService.complete(DOCUMENT_ID)).thenReturn(snapshot(DocumentStatus.READY, null));

        DocumentProcessingResponse failed = processingService.process(DOCUMENT_ID, userId, false);
        DocumentProcessingResponse retried = processingService.process(DOCUMENT_ID, userId, false);

        assertThat(failed.status()).isEqualTo(DocumentStatus.FAILED);
        assertThat(failed.processingError()).isEqualTo("Embedding provider request failed");
        assertThat(retried.status()).isEqualTo(DocumentStatus.READY);
        assertThat(retried.chunksProcessed()).isEqualTo(1);
        verify(stateService).fail(DOCUMENT_ID, "Embedding provider request failed");
        verify(stateService).complete(DOCUMENT_ID);
        verify(chunkWriter, org.mockito.Mockito.times(3)).deleteByDocumentId(DOCUMENT_ID);
    }

    @Test
    void completedAndConcurrentRequestsDoNotRegenerateEmbeddings() {
        UUID userId = UUID.randomUUID();
        when(stateService.claim(DOCUMENT_ID, userId, false))
                .thenReturn(claim(DocumentStatus.READY, false, true))
                .thenReturn(claim(DocumentStatus.PROCESSING, false, false));
        when(chunkWriter.countByDocumentId(DOCUMENT_ID)).thenReturn(4);

        DocumentProcessingResponse completed = processingService.process(DOCUMENT_ID, userId, false);
        DocumentProcessingResponse inProgress = processingService.process(DOCUMENT_ID, userId, false);

        assertThat(completed.status()).isEqualTo(DocumentStatus.READY);
        assertThat(completed.chunksProcessed()).isEqualTo(4);
        assertThat(completed.alreadyCompleted()).isTrue();
        assertThat(inProgress.status()).isEqualTo(DocumentStatus.PROCESSING);
        assertThat(inProgress.alreadyInProgress()).isTrue();
        verify(textExtractor, never()).extract(eq(DOCUMENT_ID), eq("key.txt"), eq("text/plain"));
        verify(embeddingService, never()).embed(anyList());
    }

    private DocumentProcessingClaim claim(
            DocumentStatus status,
            boolean processingRequired,
            boolean alreadyCompleted) {
        return new DocumentProcessingClaim(
                    DOCUMENT_ID, UUID.randomUUID(), "source.txt", "key.txt", "text/plain",
                    status, Instant.now(), null, null,
                processingRequired, alreadyCompleted);
    }

    private DocumentProcessingSnapshot snapshot(DocumentStatus status, String error) {
        return new DocumentProcessingSnapshot(DOCUMENT_ID, status, Instant.now(), Instant.now(), error);
    }
}
