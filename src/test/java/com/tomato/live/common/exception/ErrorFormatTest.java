package com.tomato.live.common.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tomato.live.auth.security.RestAccessDeniedHandler;
import com.tomato.live.auth.security.RestAuthenticationEntryPoint;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks that every kind of error produces the SAME JSON shape:
 * timestamp, status, error, message, path (+ fieldErrors only for validation).
 */
class ErrorFormatTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private MockHttpServletRequest request;

    @BeforeEach
    void newRequest() {
        request = new MockHttpServletRequest("POST", "/api/orders/7/status");
    }

    private JsonNode body(ResponseEntity<ApiError> response) {
        return json.valueToTree(response.getBody());
    }

    /** the five fields every error must have */
    private void assertStandardShape(JsonNode n, int status, String error) {
        assertEquals(status, n.get("status").asInt());
        assertEquals(error, n.get("error").asString());
        assertTrue(n.hasNonNull("timestamp"));
        assertTrue(n.hasNonNull("message"));
        assertEquals("/api/orders/7/status", n.get("path").asString());
    }

    // ---------- errors thrown inside controllers (GlobalExceptionHandler) ----------

    @Test
    void conflictFromTheServiceUsesTheStandardShape() {
        var r = handler.handleResponseStatus(
                new ResponseStatusException(HttpStatus.CONFLICT, "Cannot change order status"), request);

        assertEquals(409, r.getStatusCode().value());
        assertStandardShape(body(r), 409, "Conflict");
        assertFalse(body(r).has("fieldErrors"));          // only validation errors have it
    }

    @Test
    void methodNotAllowedUsesTheStandardShapeAndNamesTheSupportedMethod() {
        var r = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("GET", List.of("POST")), request);

        assertEquals(405, r.getStatusCode().value());
        assertStandardShape(body(r), 405, "Method Not Allowed");
        assertTrue(body(r).get("message").asString().contains("POST"));
    }

    @Test
    void errorsAreAlwaysSentAsJsonEvenIfTheClientAsksForAnEventStream() {
        var r = handler.handleResponseStatus(
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"), request);

        assertEquals(org.springframework.http.MediaType.APPLICATION_JSON, r.getHeaders().getContentType());
    }

    @Test
    void aClientThatLeavesALiveStreamIsNotAnError() {
        var r = handler.handleClientGone(
                new org.springframework.web.context.request.async.AsyncRequestNotUsableException("gone"), request);

        assertEquals(204, r.getStatusCode().value());     // no stack trace, no 500
    }

    @Test
    void aMissingQueryParameterIsA400InTheStandardShape() {
        var r = handler.handleMissingParameter(
                new org.springframework.web.bind.MissingServletRequestParameterException("lat", "Double"), request);

        assertEquals(400, r.getStatusCode().value());
        assertStandardShape(body(r), 400, "Bad Request");
        assertTrue(body(r).get("message").asString().contains("lat"));
    }

    @Test
    void anUnexpectedExceptionBecomesAGeneric500WithoutLeakingDetails() {
        var r = handler.handleUnexpected(
                new IllegalStateException("secret internal detail: password=hunter2"), request);

        assertEquals(500, r.getStatusCode().value());
        assertStandardShape(body(r), 500, "Internal Server Error");
        assertFalse(body(r).get("message").asString().contains("hunter2"));
    }

    @Test
    void securityExceptionsAreNotTurnedInto500() {
        // they must reach Spring Security, which answers 401 / 403 itself
        assertThrows(AccessDeniedException.class,
                () -> handler.handleUnexpected(new AccessDeniedException("no"), request));
        assertThrows(BadCredentialsException.class,
                () -> handler.handleUnexpected(new BadCredentialsException("no"), request));
    }

    @Test
    void fieldNamesAppearInAFixedOrder() throws Exception {
        ApiError error = ApiError.of(HttpStatus.BAD_REQUEST, "Validation failed", "/x",
                Map.of("email", "bad"));
        String text = json.writeValueAsString(error);

        int ts = text.indexOf("\"timestamp\"");
        int st = text.indexOf("\"status\"");
        int er = text.indexOf("\"error\"");
        int ms = text.indexOf("\"message\"");
        int pa = text.indexOf("\"path\"");
        int fe = text.indexOf("\"fieldErrors\"");
        assertTrue(ts < st && st < er && er < ms && ms < pa && pa < fe, text);
    }

    // ---------- errors Spring Security answers (before any controller runs) ----------

    @Test
    void missingOrBadTokenGives401InTheStandardShape() throws Exception {
        var entryPoint = new RestAuthenticationEntryPoint(new ApiErrorWriter(json));
        var response = new MockHttpServletResponse();

        entryPoint.commence(request, response, new BadCredentialsException("no token"));

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"));
        JsonNode n = json.readTree(response.getContentAsString());
        assertStandardShape(n, 401, "Unauthorized");
    }

    @Test
    void wrongRoleGives403InTheStandardShape() throws Exception {
        var denied = new RestAccessDeniedHandler(new ApiErrorWriter(json));
        var response = new MockHttpServletResponse();

        denied.handle(request, response, new AccessDeniedException("wrong role"));

        assertEquals(403, response.getStatus());
        JsonNode n = json.readTree(response.getContentAsString());
        assertStandardShape(n, 403, "Forbidden");
    }
}
