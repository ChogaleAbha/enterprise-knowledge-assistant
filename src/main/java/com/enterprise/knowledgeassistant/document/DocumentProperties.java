package com.enterprise.knowledgeassistant.document;

import java.nio.file.Path;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.documents")
public record DocumentProperties(
        @NotNull Path storageDirectory,
        @NotNull DataSize maxFileSize) {

    public DocumentProperties {
        if (maxFileSize != null && maxFileSize.toBytes() <= 0) {
            throw new IllegalArgumentException("Document max file size must be positive");
        }
    }
}
