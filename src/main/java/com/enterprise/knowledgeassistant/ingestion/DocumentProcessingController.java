package com.enterprise.knowledgeassistant.ingestion;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/documents")
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
public class DocumentProcessingController {

    private final DocumentProcessingService processingService;

    public DocumentProcessingController(DocumentProcessingService processingService) {
        this.processingService = processingService;
    }

    @PostMapping("/{id}/process")
    public ResponseEntity<DocumentProcessingResponse> process(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id) {
        DocumentProcessingResponse response = processingService.process(
                id, UUID.fromString(jwt.getSubject()), isAdministrator(jwt));
        HttpStatus responseStatus = response.alreadyInProgress() ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(responseStatus).body(response);
    }

    private boolean isAdministrator(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList("roles");
        return roles != null && roles.contains("ROLE_ADMIN");
    }
}
