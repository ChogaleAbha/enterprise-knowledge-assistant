package com.enterprise.knowledgeassistant.document;

import java.io.InputStream;

public record DocumentDownload(
        String originalFilename,
        String contentType,
        long fileSizeBytes,
        InputStream content) {
}
