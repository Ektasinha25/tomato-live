package com.tomato.live.common.exception;

import com.fasterxml.jackson.annotation.JsonInclude;

import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * THE one error shape of the whole API. Every error response looks like this:
 *
 * {
 *   "timestamp": "2026-12-27T10:30:00.123",
 *   "status": 409,
 *   "error": "Conflict",
 *   "message": "Cannot change order status from READY to ACCEPTED",
 *   "path": "/api/orders/7/status",
 *   "fieldErrors": { "email": "Please provide a valid email" }   <- only for validation errors
 * }
 *
 * Fields are written in exactly this order every time (a record keeps the
 * order of its components). null fields (fieldErrors) are left out.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(
        LocalDateTime timestamp,
        int status,
        String error,
        String message,
        String path,
        Map<String, String> fieldErrors
) {

    public static ApiError of(HttpStatus status, String message, String path) {
        return of(status, message, path, null);
    }

    public static ApiError of(HttpStatus status, String message, String path,
                              Map<String, String> fieldErrors) {

        Map<String, String> errors =
                (fieldErrors == null || fieldErrors.isEmpty()) ? null : fieldErrors;

        return new ApiError(
                LocalDateTime.now(),
                status.value(),
                status.getReasonPhrase(),
                message,
                path,
                errors
        );
    }
}
