package com.rinminh.backend_app.common.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.context.request.WebRequest;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    @ExceptionHandler(org.springframework.dao.ConcurrencyFailureException.class)
    ResponseEntity<Object> handleConcurrency(org.springframework.dao.ConcurrencyFailureException exception) {
        String code = exception instanceof org.springframework.dao.OptimisticLockingFailureException
                ? "STALE_RESOURCE" : "CONCURRENT_MODIFICATION";
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrors.of(code, "Resource changed. Reload or retry the same request."));
    }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    ResponseEntity<Object> handleIntegrity(org.springframework.dao.DataIntegrityViolationException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLException sql && sql.getErrorCode() == 1062
                    && sql.getMessage().contains("uk_wallet_owner_name")) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiErrors.of("CONCURRENT_MODIFICATION", "Wallet name is already in use. Choose another name."));
            }
        }
        return handleUnexpectedException(exception);
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Object> handleApiException(ApiException exception) {
        HttpHeaders headers = new HttpHeaders();
        if (exception.retryAfter() != null) headers.set("Retry-After", exception.retryAfter().toString());
        return new ResponseEntity<>(ApiErrors.of(exception.code(), exception.getMessage()), headers, exception.status());
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var errors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new ApiError.FieldError(error.getField(), "INVALID_VALUE", "Field value is invalid."))
                .distinct().toList();
        // Never include rejected values, exception messages or binding arguments (credentials).
        return new ResponseEntity<>(ApiErrors.of("INVALID_REQUEST", "Request is invalid.", errors), headers, status);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (exception instanceof org.springframework.web.multipart.MaxUploadSizeExceededException) {
            return new ResponseEntity<>(ApiErrors.of("AUDIO_TOO_LARGE", "Audio file or multipart request exceeds the upload limit."), headers, HttpStatus.PAYLOAD_TOO_LARGE);
        }
        if (status.value() == 415 && request instanceof org.springframework.web.context.request.ServletWebRequest servlet
                && "/api/v1/voice/parse".equals(servlet.getRequest().getRequestURI())) {
            return new ResponseEntity<>(ApiErrors.of("UNSUPPORTED_AUDIO_FORMAT", "Use multipart/form-data with a WAV audio file."), headers, status);
        }
        return new ResponseEntity<>(ApiErrors.of("INVALID_REQUEST", "Request is invalid."), headers, status);
    }

    @ExceptionHandler(org.springframework.web.multipart.MultipartException.class)
    ResponseEntity<Object> handleMultipart(org.springframework.web.multipart.MultipartException exception) {
        return ResponseEntity.badRequest().body(ApiErrors.of("INVALID_REQUEST", "Multipart request is invalid."));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpectedException(Exception exception) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiErrors.of("INTERNAL_ERROR", "An unexpected error occurred."));
    }
}
