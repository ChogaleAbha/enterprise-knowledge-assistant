package com.enterprise.knowledgeassistant.ingestion;

public class DocumentProcessingException extends RuntimeException {

    private final String safeMessage;

    public DocumentProcessingException(String safeMessage, Throwable cause) {
        super(safeMessage, cause);
        this.safeMessage = safeMessage;
    }

    public String safeMessage() {
        return safeMessage;
    }
}
