package com.enterprise.knowledgeassistant.document;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class DocumentFileValidator {

    private static final Map<String, String> SUPPORTED_TYPES = Map.of(
            "pdf", "application/pdf",
            "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "txt", "text/plain");

    private final DocumentProperties properties;

    public DocumentFileValidator(DocumentProperties properties) {
        this.properties = properties;
    }

    public ValidatedUpload validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new DocumentValidationException("Uploaded file must not be empty");
        }
        if (file.getSize() > properties.maxFileSize().toBytes()) {
            throw new DocumentTooLargeException();
        }

        String filename = safeFilename(file.getOriginalFilename());
        int extensionSeparator = filename.lastIndexOf('.');
        if (extensionSeparator <= 0 || extensionSeparator == filename.length() - 1) {
            throw new UnsupportedDocumentTypeException();
        }
        String extension = filename.substring(extensionSeparator + 1).toLowerCase(Locale.ROOT);
        String expectedContentType = SUPPORTED_TYPES.get(extension);
        String contentType = normalizeContentType(file.getContentType());
        if (expectedContentType == null || !expectedContentType.equals(contentType)) {
            throw new UnsupportedDocumentTypeException();
        }

        validateFileSignature(file, extension);
        return new ValidatedUpload(filename, contentType, "." + extension, file.getSize());
    }

    private String safeFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new DocumentValidationException("A filename is required");
        }
        String filename = originalFilename.replace('\\', '/');
        filename = filename.substring(filename.lastIndexOf('/') + 1)
                .replaceAll("[\\p{Cntrl}]", "_")
                .trim();
        if (filename.isBlank() || filename.length() > 1024) {
            throw new DocumentValidationException("Filename is invalid or too long");
        }
        return filename;
    }

    private String normalizeContentType(String contentType) {
        if (contentType == null) {
            return "";
        }
        int parameterSeparator = contentType.indexOf(';');
        String mediaType = parameterSeparator >= 0
                ? contentType.substring(0, parameterSeparator)
                : contentType;
        return mediaType.trim().toLowerCase(Locale.ROOT);
    }

    private void validateFileSignature(MultipartFile file, String extension) {
        try (InputStream input = file.getInputStream()) {
            byte[] header = input.readNBytes(8);
            boolean valid = switch (extension) {
                case "pdf" -> startsWith(header, "%PDF-".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                case "docx" -> header.length >= 4
                        && header[0] == 'P' && header[1] == 'K'
                        && header[2] == 3 && header[3] == 4;
                case "txt" -> noBinaryNull(header);
                default -> false;
            };
            if (!valid) {
                throw new UnsupportedDocumentTypeException();
            }
        } catch (IOException exception) {
            throw new DocumentStorageException("Unable to read uploaded document", exception);
        }
    }

    private boolean startsWith(byte[] bytes, byte[] prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int index = 0; index < prefix.length; index++) {
            if (bytes[index] != prefix[index]) {
                return false;
            }
        }
        return true;
    }

    private boolean noBinaryNull(byte[] bytes) {
        for (byte value : bytes) {
            if (value == 0) {
                return false;
            }
        }
        return true;
    }

    public record ValidatedUpload(
            String originalFilename,
            String contentType,
            String extension,
            long fileSizeBytes) {
    }
}
