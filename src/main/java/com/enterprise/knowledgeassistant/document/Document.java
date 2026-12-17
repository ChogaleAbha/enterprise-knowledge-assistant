package com.enterprise.knowledgeassistant.document;

import java.time.Instant;
import java.util.UUID;

import com.enterprise.knowledgeassistant.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

@Entity
@Table(name = "documents")
public class Document {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(name = "original_filename", nullable = false, length = 1024)
    private String originalFilename;

    @Column(name = "content_type", nullable = false, length = 255)
    private String contentType;

    @Column(name = "storage_key", nullable = false, length = 1024)
    private String storageKey;

    @Column(name = "file_size_bytes", nullable = false)
    private long fileSizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private DocumentStatus status = DocumentStatus.UPLOADED;

    @Column(name = "processing_error", columnDefinition = "text")
    private String processingError;

    @Column(name = "processing_started_at")
    private Instant processingStartedAt;

    @Column(name = "processing_completed_at")
    private Instant processingCompletedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Document() {
    }

    public Document(
            User owner,
            String originalFilename,
            String contentType,
            String storageKey,
            long fileSizeBytes) {
        this.owner = owner;
        this.title = originalFilename.length() <= 500
                ? originalFilename
                : originalFilename.substring(0, 500);
        this.originalFilename = originalFilename;
        this.contentType = contentType;
        this.storageKey = storageKey;
        this.fileSizeBytes = fileSizeBytes;
        this.status = DocumentStatus.UPLOADED;
    }

    public void markDeleted() {
        status = DocumentStatus.DELETED;
    }

    public void startProcessing(Instant startedAt) {
        status = DocumentStatus.PROCESSING;
        processingError = null;
        processingStartedAt = startedAt;
        processingCompletedAt = null;
    }

    public void completeProcessing(Instant completedAt) {
        status = DocumentStatus.READY;
        processingError = null;
        processingCompletedAt = completedAt;
    }

    public void failProcessing(String error, Instant completedAt) {
        status = DocumentStatus.FAILED;
        processingError = error;
        processingCompletedAt = completedAt;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public User getOwner() {
        return owner;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getContentType() {
        return contentType;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public long getFileSizeBytes() {
        return fileSizeBytes;
    }

    public DocumentStatus getStatus() {
        return status;
    }

    public String getProcessingError() {
        return processingError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getProcessingStartedAt() {
        return processingStartedAt;
    }

    public Instant getProcessingCompletedAt() {
        return processingCompletedAt;
    }
}
