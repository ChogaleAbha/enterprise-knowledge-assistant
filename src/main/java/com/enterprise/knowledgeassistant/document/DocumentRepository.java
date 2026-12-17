package com.enterprise.knowledgeassistant.document;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface DocumentRepository extends JpaRepository<Document, UUID> {

    Page<Document> findAllByOwner_IdAndStatusNot(
            UUID ownerId,
            DocumentStatus excludedStatus,
            Pageable pageable);

    Optional<Document> findByIdAndOwner_IdAndStatusNot(
            UUID id,
            UUID ownerId,
            DocumentStatus excludedStatus);

    Optional<Document> findByIdAndStatusNot(UUID id, DocumentStatus excludedStatus);

    Optional<Document> findByIdAndOwner_Id(UUID id, UUID ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select document from Document document where document.id = :documentId")
    Optional<Document> findByIdForProcessing(@Param("documentId") UUID documentId);
}
