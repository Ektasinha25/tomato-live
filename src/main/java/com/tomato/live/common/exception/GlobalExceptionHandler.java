
package com.tomato.live.common.exception;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;
import java.util.TreeMap;

/**
 * Turns EVERY exception that escapes a controller into the standard ApiError JSON.
 * (401 and 403 for missing/insufficient login are produced earlier, by Spring
 * Security - see RestAuthenticationEntryPoint and RestAccessDeniedHandler.)
 *
 * Spring picks the MOST SPECIFIC handler for an exception, so the very general
 * handleUnexpected(Exception) at the bottom only catches what nothing else did.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // ---------------- errors we throw ourselves ----------------

    @ExceptionHandler(EmailAlreadyExistsException.class)
    public ResponseEntity<ApiError> handleEmailAlreadyExists(
            EmailAlreadyExistsException ex, HttpServletRequest request) {

        return build(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ApiError> handleInvalidCredentials(
            InvalidCredentialsException ex, HttpServletRequest request) {

        return build(HttpStatus.UNAUTHORIZED, ex.getMessage(), request);
    }

    // throw new ResponseStatusException(404, "...")  - used in OrderService for 403 / 404 / 409
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> handleResponseStatus(
            ResponseStatusException ex, HttpServletRequest request) {

        HttpStatus status = HttpStatus.valueOf(ex.getStatusCode().value());
        return build(status, ex.getReason(), request);
    }

    // ---------------- bad requests (400) ----------------

    // @Valid failed: one message per field
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidationErrors(
            MethodArgumentNotValidException ex, HttpServletRequest request) {

        // TreeMap = alphabetical, so the order is the same on every response
        Map<String, String> fieldErrors = new TreeMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> fieldErrors.put(error.getField(), error.getDefaultMessage()));

        ApiError body = ApiError.of(HttpStatus.BAD_REQUEST, "Validation failed",
                request.getRequestURI(), fieldErrors);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    // a required header is missing, e.g. no Idempotency-Key
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiError> handleMissingHeader(
            MissingRequestHeaderException ex, HttpServletRequest request) {

        return build(HttpStatus.BAD_REQUEST,
                "Required header is missing: " + ex.getHeaderName(), request);
    }

    // a required ?query=parameter is missing (e.g. /nearby without lat)
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiError> handleMissingParameter(
            MissingServletRequestParameterException ex, HttpServletRequest request) {

        return build(HttpStatus.BAD_REQUEST,
                "Required parameter is missing: " + ex.getParameterName(), request);
    }

    // broken JSON, empty body, or a value that is not allowed (e.g. status "FLYING")
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableBody(
            HttpMessageNotReadableException ex, HttpServletRequest request) {

        return build(HttpStatus.BAD_REQUEST,
                "Request body is missing, malformed or has an invalid value", request);
    }

    // e.g. GET /api/orders/abc  (the id must be a number)
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex, HttpServletRequest request) {

        return build(HttpStatus.BAD_REQUEST,
                "Invalid value for '" + ex.getName() + "'", request);
    }

    // ---------------- errors Spring itself used to answer in its own format ----------------

    // 404: the URL does not exist
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> handleNoResource(
            NoResourceFoundException ex, HttpServletRequest request) {

        return build(HttpStatus.NOT_FOUND, "No endpoint found for this URL", request);
    }

    // 405: the URL exists but not for this HTTP method (e.g. GET on a POST-only URL)
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {

        String message = "Method " + ex.getMethod() + " is not supported for this endpoint";
        if (ex.getSupportedHttpMethods() != null && !ex.getSupportedHttpMethods().isEmpty()) {
            message += ". Supported: " + ex.getSupportedHttpMethods();
        }
        return build(HttpStatus.METHOD_NOT_ALLOWED, message, request);
    }

    // 415: the body is not JSON (wrong Content-Type header)
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> handleMediaTypeNotSupported(
            HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {

        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "Content type is not supported: send the body as application/json", request);
    }

    // ---------------- the safety net: anything else -> 500 ----------------

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {

        // Login problems belong to Spring Security (it answers 401 / 403 itself).
        // Do not swallow them into a 500 if one ever gets thrown inside a controller.
        if (ex instanceof AccessDeniedException || ex instanceof AuthenticationException) {
            throw (RuntimeException) ex;
        }

        // The full stack trace goes to the server log for YOU to debug...
        log.error("Unexpected error on {} {}", request.getMethod(), request.getRequestURI(), ex);

        // ...but the client only gets a generic message, never internal details.
        return build(HttpStatus.INTERNAL_SERVER_ERROR,
                "Unexpected server error. Please try again later.", request);
    }

    // A live-tracking client (SSE) closed its connection. That is perfectly normal
    // (phone locked, app closed), so it is not an error worth a stack trace.
    // (Spring always picks the most specific handler, so this wins over the catch-all.)
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public ResponseEntity<Void> handleClientGone(AsyncRequestNotUsableException ex, HttpServletRequest request) {
        log.debug("Client disconnected from {} {}", request.getMethod(), request.getRequestURI());
        return ResponseEntity.noContent().build();
    }

    // ---------------- helper ----------------

    private ResponseEntity<ApiError> build(HttpStatus status, String message, HttpServletRequest request) {
        // The content type is set explicitly on purpose. A live-tracking client sends
        // "Accept: text/event-stream"; without this, Spring would try to write our JSON
        // error as an event stream, fail, and send an EMPTY body.
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiError.of(status, message, request.getRequestURI()));
    }
}
