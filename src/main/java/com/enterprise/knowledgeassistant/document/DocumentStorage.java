package com.enterprise.knowledgeassistant.document;

import java.io.IOException;
import java.io.InputStream;

public interface DocumentStorage {

    String store(InputStream content, String extension);

    InputStream open(String storageKey) throws IOException;

    void delete(String storageKey);
}
