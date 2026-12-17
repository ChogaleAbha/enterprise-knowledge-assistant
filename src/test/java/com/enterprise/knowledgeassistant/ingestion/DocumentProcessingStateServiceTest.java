package com.enterprise.knowledgeassistant.ingestion;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.enterprise.knowledgeassistant.document.Document;
import com.enterprise.knowledgeassistant.document.DocumentNotFoundException;
import com.enterprise.knowledgeassistant.document.DocumentRepository;
import com.enterprise.knowledgeassistant.document.DocumentStatus;
import com.enterprise.knowledgeassistant.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocumentProcessingStateServiceTest {

    @Test
    void claimsFailedDocumentsForRetryAndHidesOtherOwnersDocuments() {
        UUID documentId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        DocumentRepository repository = mock(DocumentRepository.class);
        User owner = new User("owner@example.com", "unused", "Owner");
        ReflectionTestUtils.setField(owner, "id", ownerId);
        Document document = new Document(owner, "file.txt", "text/plain", "file.txt", 1);
        ReflectionTestUtils.setField(document, "id", documentId);
        document.failProcessing("previous attempt failed", Instant.now());
        when(repository.findByIdForProcessing(documentId)).thenReturn(Optional.of(document));

        DocumentProcessingStateService service = new DocumentProcessingStateService(repository);

        assertThatThrownBy(() -> service.claim(documentId, otherId, false))
                .isInstanceOf(DocumentNotFoundException.class);
        var claim = service.claim(documentId, ownerId, false);
        assertThat(claim.processingRequired()).isTrue();
        assertThat(claim.status()).isEqualTo(DocumentStatus.PROCESSING);
        assertThat(document.getStatus()).isEqualTo(DocumentStatus.PROCESSING);
    }
}
