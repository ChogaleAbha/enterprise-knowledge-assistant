package com.enterprise.knowledgeassistant.document;

public class UnsupportedDocumentTypeException extends RuntimeException {

    public UnsupportedDocumentTypeException() {
        super("Only PDF, DOCX, and TXT documents are supported");
    }
}
