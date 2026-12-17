package com.enterprise.knowledgeassistant.rag;

import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/rag")
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
public class RagQuestionAnsweringController {

    private final RagQuestionAnsweringService questionAnsweringService;

    public RagQuestionAnsweringController(RagQuestionAnsweringService questionAnsweringService) {
        this.questionAnsweringService = questionAnsweringService;
    }

    @PostMapping("/ask")
    @Operation(
            summary = "Answer a question using the authenticated user's documents",
            description = "Retrieves relevant ready document chunks owned by the authenticated user and returns a grounded answer with source references.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Question answered or insufficient context reported"),
            @ApiResponse(responseCode = "400", description = "Question is invalid"),
            @ApiResponse(responseCode = "401", description = "Authentication is required"),
            @ApiResponse(responseCode = "503", description = "Retrieval or answer provider is unavailable")
    })
    public RagAnswerResponse ask(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody RagQuestionRequest request) {
        return questionAnsweringService.answer(
                UUID.fromString(jwt.getSubject()),
                request.question());
    }
}
