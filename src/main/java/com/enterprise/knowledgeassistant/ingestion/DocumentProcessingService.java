package com.enterprise.knowledgeassistant.ingestion;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.enterprise.knowledgeassistant.document.DocumentStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
public class DocumentProcessingService {

    private static final Logger log = LoggerFactory.getLogger(DocumentProcessingService.class);

    private final DocumentProcessingStateService stateService;
    private final DocumentTextExtractor textExtractor;
    private final DocumentChunker chunker;
    private final SpringAiEmbeddingService embeddingService;
    private final DocumentChunkWriter chunkWriter;
    private final IngestionProperties properties;

    public DocumentProcessingService(
            DocumentProcessingStateService stateService,
            DocumentTextExtractor textExtractor,
            DocumentChunker chunker,
            SpringAiEmbeddingService embeddingService,
            DocumentChunkWriter chunkWriter,
            IngestionProperties properties) {
        this.stateService = stateService;
        this.textExtractor = textExtractor;
        this.chunker = chunker;
        this.embeddingService = embeddingService;
        this.chunkWriter = chunkWriter;
        this.properties = properties;
    }

    public DocumentProcessingResponse process(UUID documentId, UUID requesterId, boolean administrator) {
        DocumentProcessingClaim claim = stateService.claim(documentId, requesterId, administrator);
        if (!claim.processingRequired()) {
            return response(
                    new DocumentProcessingSnapshot(
                            claim.documentId(),
                            claim.status(),
                            claim.processingStartedAt(),
                            claim.processingCompletedAt(),
                            claim.processingError()),
                    claim.alreadyCompleted() ? chunkWriter.countByDocumentId(documentId) : 0,
                    claim.alreadyCompleted(),
                    claim.status() == DocumentStatus.PROCESSING);
        }

        try {
            List<ExtractedTextSegment> extracted = textExtractor.extract(
                    documentId, claim.storageKey(), claim.contentType());
            List<TextChunk> chunks = withSearchMetadata(
                    claim, chunker.chunk(documentId, extracted));
            if (chunks.isEmpty()) {
                throw new DocumentProcessingException("Document contains no extractable text", null);
            }

            chunkWriter.deleteByDocumentId(documentId);
            persistEmbeddedBatches(chunks);
            DocumentProcessingSnapshot completed = stateService.complete(documentId);
            return response(completed, chunks.size(), false, false);
        } catch (DocumentProcessingException exception) {
            return fail(documentId, exception.safeMessage(), exception);
        } catch (DataAccessException exception) {
            DocumentProcessingException failure =
                    new DocumentProcessingException("Document chunks could not be stored", exception);
            return fail(documentId, failure.safeMessage(), failure);
        }
    }

    private void persistEmbeddedBatches(List<TextChunk> chunks) {
        for (int start = 0; start < chunks.size(); start += properties.embeddingBatchSize()) {
            int end = Math.min(start + properties.embeddingBatchSize(), chunks.size());
            List<TextChunk> batch = chunks.subList(start, end);
            List<float[]> vectors = embeddingService.embed(batch.stream().map(TextChunk::content).toList());
            List<EmbeddedTextChunk> embeddedChunks = new ArrayList<>(batch.size());
            for (int index = 0; index < batch.size(); index++) {
                embeddedChunks.add(new EmbeddedTextChunk(batch.get(index), vectors.get(index)));
            }
            chunkWriter.saveBatch(embeddedChunks);
        }
    }

    private List<TextChunk> withSearchMetadata(
            DocumentProcessingClaim claim,
            List<TextChunk> chunks) {
        return chunks.stream()
                .map(chunk -> {
                    var metadata = new java.util.LinkedHashMap<>(chunk.metadata());
                    metadata.put("ownerId", claim.ownerId().toString());
                    metadata.put("documentId", claim.documentId().toString());
                    metadata.put("documentName", claim.documentName());
                    metadata.put("chunkIndex", chunk.chunkIndex());
                    metadata.put("documentStatus", DocumentStatus.PROCESSING.name());
                    return new TextChunk(chunk.documentId(), chunk.chunkIndex(), chunk.content(), Map.copyOf(metadata));
                })
                .toList();
    }

    private DocumentProcessingResponse fail(
            UUID documentId,
            String safeMessage,
            DocumentProcessingException failure) {
        log.error("Document processing failed for document {}: {}", documentId, safeMessage, failure);
        try {
            chunkWriter.deleteByDocumentId(documentId);
        } catch (RuntimeException cleanupFailure) {
            failure.addSuppressed(cleanupFailure);
            log.error("Failed to remove partial chunks for document {}", documentId, cleanupFailure);
        }
        DocumentProcessingSnapshot failed = stateService.fail(documentId, safeMessage);
        return response(failed, 0, false, false);
    }

    private DocumentProcessingResponse response(
            DocumentProcessingSnapshot snapshot,
            int chunksProcessed,
            boolean alreadyCompleted,
            boolean alreadyInProgress) {
        return new DocumentProcessingResponse(
                snapshot.documentId(),
                snapshot.status(),
                chunksProcessed,
                snapshot.processingStartedAt(),
                snapshot.processingCompletedAt(),
                snapshot.processingError(),
                alreadyCompleted,
                alreadyInProgress);
    }
}
