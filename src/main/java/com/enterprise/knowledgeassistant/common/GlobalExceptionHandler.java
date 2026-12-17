package com.enterprise.knowledgeassistant.common;

import java.time.Instant;
import java.util.List;

import com.enterprise.knowledgeassistant.document.DocumentNotFoundException;
import com.enterprise.knowledgeassistant.document.DocumentStorageException;
import com.enterprise.knowledgeassistant.document.DocumentTooLargeException;
import com.enterprise.knowledgeassistant.document.DocumentValidationException;
import com.enterprise.knowledgeassistant.document.InvalidDocumentQueryException;
import com.enterprise.knowledgeassistant.document.UnsupportedDocumentTypeException;
import com.enterprise.knowledgeassistant.rag.RagProviderUnavailableException;
import com.enterprise.knowledgeassistant.security.InvalidCredentialsException;
import com.enterprise.knowledgeassistant.search.InvalidSearchRequestException;
import com.enterprise.knowledgeassistant.search.SearchProviderUnavailableException;
import com.enterprise.knowledgeassistant.user.DuplicateEmailException;
import com.enterprise.knowledgeassistant.user.UserNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(
            MethodArgumentNotValidException exception,
            HttpServletRequest request) {
        List<String> details = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .toList();
        return errorResponse(HttpStatus.BAD_REQUEST, "Request validation failed",
                request.getRequestURI(), details);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableRequest(HttpServletRequest request) {
        return errorResponse(HttpStatus.BAD_REQUEST, "Request body is invalid",
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler({
            DocumentValidationException.class,
            InvalidDocumentQueryException.class,
            MissingServletRequestPartException.class
    })
    public ResponseEntity<ApiError> handleInvalidDocumentRequest(
            Exception exception,
            HttpServletRequest request) {
        return errorResponse(HttpStatus.BAD_REQUEST, exception.getMessage(),
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler(UnsupportedDocumentTypeException.class)
    public ResponseEntity<ApiError> handleUnsupportedDocument(
            UnsupportedDocumentTypeException exception,
            HttpServletRequest request) {
        return errorResponse(HttpStatus.UNSUPPORTED_MEDIA_TYPE, exception.getMessage(),
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler({DocumentTooLargeException.class, MaxUploadSizeExceededException.class})
    public ResponseEntity<ApiError> handleDocumentTooLarge(HttpServletRequest request) {
        return errorResponse(HttpStatus.PAYLOAD_TOO_LARGE, "Document exceeds the maximum upload size",
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleInvalidParameter(HttpServletRequest request) {
        return errorResponse(HttpStatus.BAD_REQUEST, "Request parameter is invalid",
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler(InvalidSearchRequestException.class)
    public ResponseEntity<ApiError> handleInvalidSearchRequest(
            InvalidSearchRequestException exception,
            HttpServletRequest request) {
        return errorResponse(HttpStatus.BAD_REQUEST, exception.getMessage(),
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler(SearchProviderUnavailableException.class)
    public ResponseEntity<ApiError> handleSearchUnavailable(HttpServletRequest request) {
        return errorResponse(HttpStatus.SERVICE_UNAVAILABLE, "Semantic search is temporarily unavailable",
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler(RagProviderUnavailableException.class)
    public ResponseEntity<ApiError> handleRagUnavailable(
            RagProviderUnavailableException exception,
            HttpServletRequest request) {
        log.error("RAG question-answering request failed for {} ({})",
                request.getRequestURI(), exception.getClass().getSimpleName());
        return errorResponse(HttpStatus.SERVICE_UNAVAILABLE,
                "Question answering is temporarily unavailable",
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler(DuplicateEmailException.class)
    public ResponseEntity<ApiError> handleDuplicateEmail(
            DuplicateEmailException exception,
            HttpServletRequest request) {
        return errorResponse(HttpStatus.CONFLICT, exception.getMessage(),
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ApiError> handleInvalidCredentials(HttpServletRequest request) {
        return errorResponse(HttpStatus.UNAUTHORIZED, "Invalid email or password",
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ApiError> handleUserNotFound(HttpServletRequest request) {
        return errorResponse(HttpStatus.NOT_FOUND, "User was not found",
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler(DocumentNotFoundException.class)
    public ResponseEntity<ApiError> handleDocumentNotFound(HttpServletRequest request) {
        return errorResponse(HttpStatus.NOT_FOUND, "Document was not found",
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler(DocumentStorageException.class)
    public ResponseEntity<ApiError> handleDocumentStorageFailure(
            DocumentStorageException exception,
            HttpServletRequest request) {
        log.error("Document storage operation failed for {}", request.getRequestURI(), exception);
        return errorResponse(HttpStatus.SERVICE_UNAVAILABLE, "Document storage is temporarily unavailable",
                request.getRequestURI(), List.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(
            Exception exception,
            HttpServletRequest request) {
        log.error("Unhandled request failure for {}", request.getRequestURI(), exception);
        return errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred",
                request.getRequestURI(), List.of());
    }

    private ResponseEntity<ApiError> errorResponse(
            HttpStatus status,
            String message,
            String path,
            List<String> details) {
        ApiError body = new ApiError(Instant.now(), status.value(), status.getReasonPhrase(),
                message, path, details);
        return ResponseEntity.status(status).body(body);
    }
}
