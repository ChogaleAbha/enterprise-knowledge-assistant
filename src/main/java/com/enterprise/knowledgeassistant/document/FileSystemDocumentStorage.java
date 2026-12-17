package com.enterprise.knowledgeassistant.document;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Component;

@Component
public class FileSystemDocumentStorage implements DocumentStorage {

    private final Path storageRoot;

    public FileSystemDocumentStorage(DocumentProperties properties) {
        this.storageRoot = properties.storageDirectory().toAbsolutePath().normalize();
    }

    @Override
    public String store(InputStream content, String extension) {
        String normalizedExtension = extension.toLowerCase(Locale.ROOT);
        if (!normalizedExtension.matches("\\.(pdf|docx|txt)")) {
            throw new DocumentStorageException("Invalid generated document extension");
        }

        String storageKey = UUID.randomUUID() + normalizedExtension;
        Path destination = resolve(storageKey);
        try {
            Files.createDirectories(storageRoot);
            Files.copy(content, destination);
            return storageKey;
        } catch (IOException exception) {
            try {
                Files.deleteIfExists(destination);
            } catch (IOException cleanupException) {
                exception.addSuppressed(cleanupException);
            }
            throw new DocumentStorageException("Unable to store uploaded document", exception);
        }
    }

    @Override
    public InputStream open(String storageKey) throws IOException {
        return Files.newInputStream(resolve(storageKey));
    }

    @Override
    public void delete(String storageKey) {
        try {
            Files.deleteIfExists(resolve(storageKey));
        } catch (IOException exception) {
            throw new DocumentStorageException("Unable to remove stored document", exception);
        }
    }

    private Path resolve(String storageKey) {
        String[] parts = storageKey == null ? new String[0] : storageKey.split("\\.", -1);
        if (parts.length != 2 || !UUID.fromString(parts[0]).toString().equals(parts[0])
                || !parts[1].matches("pdf|docx|txt")) {
            throw new DocumentStorageException("Invalid document storage key");
        }
        Path resolved = storageRoot.resolve(storageKey).normalize();
        if (!resolved.startsWith(storageRoot) || resolved.equals(storageRoot)) {
            throw new DocumentStorageException("Invalid document storage key");
        }
        return resolved;
    }
}
