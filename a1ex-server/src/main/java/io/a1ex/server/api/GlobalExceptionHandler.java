package io.a1ex.server.api;

import io.a1ex.common.error.*;
import io.a1ex.common.util.SecretMasker;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.io.IOException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(A1exException.class)
    ResponseEntity<ApiError> domain(A1exException e) {
        int status = switch (e.code()) {
            case VALIDATION_ERROR -> 400;
            case SECURITY_VIOLATION -> 403;
            case NOT_FOUND -> 404;
            case CONFLICT -> 409;
            case EXTERNAL_SERVICE_ERROR -> 502;
            case SERVICE_UNAVAILABLE -> 503;
            case STORAGE_ERROR, INTERNAL_ERROR -> 500;
        };
        String message = status >= 500 ? "Service operation failed" : SecretMasker.redact(e.getMessage());
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(new ApiError(e.code(), message));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, BindException.class,
            ConstraintViolationException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiError> invalid() {
        return ResponseEntity.badRequest().body(new ApiError(ErrorCode.VALIDATION_ERROR, "Invalid request data"));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception e, HttpServletResponse output) {
        // Tomcat dispatches a disconnected SSE socket here after the stream has committed.
        // The emitter owns run cancellation. Writing a second (JSON) response would fail again.
        if (output.isCommitted()) {
            if (!(e instanceof IOException)) LOG.warn("Failure after response commit: {}", e.getClass().getName());
            return null;
        }
        if (e instanceof ErrorResponse response && response.getStatusCode().is4xxClientError()) {
            var code = response.getStatusCode().value() == 404 ? ErrorCode.NOT_FOUND : ErrorCode.VALIDATION_ERROR;
            return ResponseEntity.status(response.getStatusCode()).body(new ApiError(code, "Invalid request"));
        }
        LOG.error("Unhandled request failure of type {}", e.getClass().getName());
        return ResponseEntity.internalServerError().body(new ApiError(ErrorCode.INTERNAL_ERROR, "Internal server error"));
    }
}
