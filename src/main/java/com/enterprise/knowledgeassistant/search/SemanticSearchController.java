package com.enterprise.knowledgeassistant.search;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/search")
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
public class SemanticSearchController {

    private final SemanticSearchService searchService;

    public SemanticSearchController(SemanticSearchService searchService) {
        this.searchService = searchService;
    }

    @PostMapping
    public SemanticSearchResponse search(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody SemanticSearchRequest request) {
        List<String> roles = jwt.getClaimAsStringList("roles");
        boolean administrator = roles != null && roles.contains("ROLE_ADMIN");
        return searchService.search(UUID.fromString(jwt.getSubject()), administrator, request);
    }
}
