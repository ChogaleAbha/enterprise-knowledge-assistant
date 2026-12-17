package com.enterprise.knowledgeassistant.document;

public class DocumentTooLargeException extends RuntimeException {

    public DocumentTooLargeException() {
        super("Document exceeds the configured maximum file size");
    }
}
