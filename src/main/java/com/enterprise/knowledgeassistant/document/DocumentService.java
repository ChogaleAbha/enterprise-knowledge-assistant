package com.enterprise.knowledgeassistant.document;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.util.UUID;

import com.enterprise.knowledgeassistant.document.DocumentFileValidator.ValidatedUpload;
import com.enterprise.knowledgeassistant.user.User;
import com.enterprise.knowledgeassistant.user.UserNotFoundException;
import com.enterprise.knowledgeassistant.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);

    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    private final DocumentFileValidator fileValidator;
    private final DocumentStorage documentStorage;
    private final TransactionTemplate transactionTemplate;

    public DocumentService(
            DocumentRepository documentRepository,
            UserRepository userRepository,
            DocumentFileValidator fileValidator,
            DocumentStorage documentStorage,
            PlatformTransactionManager transactionManager) {
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
        this.fileValidator = fileValidator;
        this.documentStorage = documentStorage;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public DocumentDetailResponse upload(UUID ownerId, MultipartFile file) {
        ValidatedUpload upload = fileValidator.validate(file);
        User owner = userRepository.findById(ownerId).orElseThrow(UserNotFoundException::new);

        String storageKey;
        try (InputStream input = file.getInputStream()) {
            storageKey = documentStorage.store(input, upload.extension());
        } catch (IOException exception) {
            throw new DocumentStorageException("Unable to read uploaded document", exception);
        }
        registerRollbackCleanup(storageKey);

        Document document = new Document(
                owner,
                upload.originalFilename(),
                upload.contentType(),
                storageKey,
                upload.fileSizeBytes());
        return DocumentDetailResponse.from(documentRepository.saveAndFlush(document));
    }

    @Transactional(readOnly = true)
    public Page<DocumentSummaryResponse> list(
            UUID ownerId,
            int page,
            int size,
            String sortBy,
            Sort.Direction direction) {
        if (page < 0 || size < 1 || size > 100) {
            throw new InvalidDocumentQueryException("Page must be non-negative and size must be from 1 to 100");
        }
        String property = switch (sortBy) {
            case "createdAt", "originalFilename", "fileSizeBytes", "status" -> sortBy;
            default -> throw new InvalidDocumentQueryException("Unsupported document sort field");
        };
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by(direction, property));
        return documentRepository.findAllByOwner_IdAndStatusNot(
                        ownerId, DocumentStatus.DELETED, pageRequest)
                .map(DocumentSummaryResponse::from);
    }

    @Transactional(readOnly = true)
    public DocumentDetailResponse get(UUID documentId, UUID requesterId, boolean administrator) {
        return DocumentDetailResponse.from(findAccessible(documentId, requesterId, administrator));
    }

    @Transactional(readOnly = true)
    public DocumentDownload download(UUID documentId, UUID requesterId, boolean administrator) {
        Document document = findAccessible(documentId, requesterId, administrator);
        try {
            return new DocumentDownload(
                    document.getOriginalFilename(),
                    document.getContentType(),
                    document.getFileSizeBytes(),
                    documentStorage.open(document.getStorageKey()));
        } catch (NoSuchFileException exception) {
            throw new DocumentNotFoundException();
        } catch (IOException exception) {
            throw new DocumentStorageException("Unable to read stored document", exception);
        }
    }

    public void delete(UUID documentId, UUID requesterId, boolean administrator) {
        Document tombstone = transactionTemplate.execute(status -> {
            Document document = findForDeletion(documentId, requesterId, administrator);
            if (document.getStatus() != DocumentStatus.DELETED) {
                document.markDeleted();
                return documentRepository.saveAndFlush(document);
            }
            return document;
        });
        if (tombstone == null) {
            throw new IllegalStateException("Document deletion transaction returned no document");
        }

        documentStorage.delete(tombstone.getStorageKey());

        transactionTemplate.executeWithoutResult(status -> documentRepository.deleteById(documentId));
    }

    private Document findAccessible(UUID documentId, UUID requesterId, boolean administrator) {
        if (administrator) {
            return documentRepository.findByIdAndStatusNot(documentId, DocumentStatus.DELETED)
                    .orElseThrow(DocumentNotFoundException::new);
        }
        return documentRepository.findByIdAndOwner_IdAndStatusNot(
                        documentId, requesterId, DocumentStatus.DELETED)
                .orElseThrow(DocumentNotFoundException::new);
    }

    private Document findForDeletion(UUID documentId, UUID requesterId, boolean administrator) {
        if (administrator) {
            return documentRepository.findById(documentId).orElseThrow(DocumentNotFoundException::new);
        }
        return documentRepository.findByIdAndOwner_Id(documentId, requesterId)
                .orElseThrow(DocumentNotFoundException::new);
    }

    private void registerRollbackCleanup(String storageKey) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    try {
                        documentStorage.delete(storageKey);
                    } catch (DocumentStorageException exception) {
                        log.error("Failed to clean up uploaded file after transaction rollback", exception);
                    }
                }
            }
        });
    }
}
