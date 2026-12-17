package com.enterprise.knowledgeassistant.ingestion;

import java.time.Instant;
import java.util.UUID;

import com.enterprise.knowledgeassistant.document.Document;
import com.enterprise.knowledgeassistant.document.DocumentNotFoundException;
import com.enterprise.knowledgeassistant.document.DocumentRepository;
import com.enterprise.knowledgeassistant.document.DocumentStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DocumentProcessingStateService {

    private final DocumentRepository documentRepository;
    private final JdbcTemplate jdbcTemplate;

    public DocumentProcessingStateService(DocumentRepository documentRepository, JdbcTemplate jdbcTemplate) {
        this.documentRepository = documentRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public DocumentProcessingClaim claim(UUID documentId, UUID requesterId, boolean administrator) {
        Document document = findLocked(documentId);
        if (document.getStatus() == DocumentStatus.DELETED
                || (!administrator && !document.getOwner().getId().equals(requesterId))) {
            throw new DocumentNotFoundException();
        }
        if (document.getStatus() == DocumentStatus.READY) {
            return claim(document, false, true);
        }
        if (document.getStatus() == DocumentStatus.PROCESSING) {
            return claim(document, false, false);
        }

        document.startProcessing(Instant.now());
        updateChunkStatus(documentId, DocumentStatus.PROCESSING);
        return claim(document, true, false);
    }

    @Transactional
    public DocumentProcessingSnapshot complete(UUID documentId) {
        Document document = findLocked(documentId);
        if (document.getStatus() != DocumentStatus.PROCESSING) {
            throw new DocumentProcessingException("Document processing state changed", null);
        }
        document.completeProcessing(Instant.now());
        updateChunkStatus(documentId, DocumentStatus.READY);
        return snapshot(document);
    }

    @Transactional
    public DocumentProcessingSnapshot fail(UUID documentId, String safeMessage) {
        Document document = findLocked(documentId);
        if (document.getStatus() == DocumentStatus.PROCESSING) {
            document.failProcessing(safeMessage, Instant.now());
            updateChunkStatus(documentId, DocumentStatus.FAILED);
        }
        return snapshot(document);
    }

    private Document findLocked(UUID documentId) {
        return documentRepository.findByIdForProcessing(documentId)
                .orElseThrow(DocumentNotFoundException::new);
    }

    private DocumentProcessingClaim claim(
            Document document,
            boolean processingRequired,
            boolean alreadyCompleted) {
        return new DocumentProcessingClaim(
                document.getId(),
                document.getOwner().getId(),
                document.getOriginalFilename(),
                document.getStorageKey(),
                document.getContentType(),
                document.getStatus(),
                document.getProcessingStartedAt(),
                document.getProcessingCompletedAt(),
                document.getProcessingError(),
                processingRequired,
                alreadyCompleted);
    }

    private DocumentProcessingSnapshot snapshot(Document document) {
        return new DocumentProcessingSnapshot(
                document.getId(),
                document.getStatus(),
                document.getProcessingStartedAt(),
                document.getProcessingCompletedAt(),
                document.getProcessingError());
    }

    private void updateChunkStatus(UUID documentId, DocumentStatus status) {
        jdbcTemplate.update("""
                UPDATE document_chunks
                SET metadata = jsonb_set(metadata, '{documentStatus}', to_jsonb(CAST(? AS text)), true)
                WHERE document_id = ?
                """, status.name(), documentId);
    }
}
