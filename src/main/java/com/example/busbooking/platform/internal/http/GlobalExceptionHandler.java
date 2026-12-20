package com.example.busbooking.platform.internal.http;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.ApiErrorWriter;
import com.example.busbooking.platform.api.ApiException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.*;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import java.util.*;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private final ApiErrorWriter errors;
    public GlobalExceptionHandler(ApiErrorWriter errors) { this.errors = errors; }

    /** Every module error carries its own status, code, client message, details and headers. */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Object> api(ApiException error, WebRequest request) {
        ApiError api = error.error();
        HttpHeaders headers = new HttpHeaders();
        api.headers().forEach(headers::set);
        return reply(request, api.status(), api.code(), error.clientMessage(), api.details(), headers);
    }

    @ExceptionHandler({org.springframework.dao.PessimisticLockingFailureException.class,
            org.springframework.dao.QueryTimeoutException.class,
            org.springframework.jdbc.CannotGetJdbcConnectionException.class,
            org.springframework.transaction.CannotCreateTransactionException.class})
    public ResponseEntity<Object> temporarilyUnavailable(RuntimeException failure, WebRequest request) {
        ApiError api = errors.businessUnavailable(failure);
        HttpHeaders headers = new HttpHeaders();
        api.headers().forEach(headers::set);
        return reply(request, api.status(), api.code(), api.clientMessage(), api.details(), headers);
    }

    @ExceptionHandler(DataAccessResourceFailureException.class)
    public ResponseEntity<Object> resourceFailure(DataAccessResourceFailureException failure, WebRequest request) {
        return ApiErrorWriter.isConnectionTimeout(failure)
                ? temporarilyUnavailable(failure, request)
                : unexpected(failure, request);
    }

    /** Dates that parse but overflow later arithmetic. */
    @ExceptionHandler(java.time.DateTimeException.class)
    public ResponseEntity<Object> invalidDate(WebRequest request) {
        return reply(request, 400, "INVALID_REQUEST", "Request cannot be processed", Map.of(), new HttpHeaders());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> unexpected(Exception error, WebRequest request) {
        // The client gets a generic body; the cause stays in the server log for operators.
        LOG.error("event=unexpected_error path={}", request.getDescription(false), error);
        // Do not serialize SQL, credentials, rejected values or exception messages.
        return reply(request, 500, "INTERNAL_ERROR", "An internal error occurred", Map.of(), new HttpHeaders());
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException error,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> details = new TreeMap<>();
        error.getBindingResult().getFieldErrors().forEach(field ->
                details.putIfAbsent(field.getField(), Objects.requireNonNullElse(field.getDefaultMessage(), "Invalid value")));
        return reply(request, 400, "VALIDATION_ERROR", "Request validation failed", details, headers);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception error, Object body,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String code = switch (status.value()) {
            case 400 -> "INVALID_REQUEST";
            case 404 -> "NOT_FOUND";
            case 405 -> "METHOD_NOT_ALLOWED";
            case 415 -> "UNSUPPORTED_MEDIA_TYPE";
            default -> status.is5xxServerError() ? "INTERNAL_ERROR" : "INVALID_REQUEST";
        };
        String message = status.is5xxServerError() ? "An internal error occurred" : "Request cannot be processed";
        return reply(request, status.value(), code, message, Map.of(), headers);
    }

    private ResponseEntity<Object> reply(WebRequest request, int status, String code, String message,
                                          Map<String, String> details, HttpHeaders source) {
        HttpHeaders headers = new HttpHeaders();
        headers.putAll(source);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setCacheControl(CacheControl.noStore());
        String path = ((ServletWebRequest) request).getRequest().getRequestURI();
        return new ResponseEntity<>(errors.body(path, status, code, message, details), headers, HttpStatusCode.valueOf(status));
    }
}
