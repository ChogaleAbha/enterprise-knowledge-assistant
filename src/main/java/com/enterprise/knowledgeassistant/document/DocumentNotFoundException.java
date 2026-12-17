package com.enterprise.knowledgeassistant.document;

public class DocumentNotFoundException extends RuntimeException {

    public DocumentNotFoundException() {
        super("Document was not found");
    }
}
