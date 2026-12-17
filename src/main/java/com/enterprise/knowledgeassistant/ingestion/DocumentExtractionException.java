package com.enterprise.knowledgeassistant.ingestion;

public class DocumentExtractionException extends DocumentProcessingException {

    public DocumentExtractionException(String safeMessage, Throwable cause) {
        super(safeMessage, cause);
    }
}
