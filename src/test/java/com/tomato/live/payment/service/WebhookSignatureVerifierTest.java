package com.tomato.live.payment.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

/**
 * Tests the signature check on its own (no Spring, no database).
 * "Now" is frozen at NOW so we can test old and future timestamps exactly.
 */
class WebhookSignatureVerifierTest {

    private static final String SECRET = "whsec_aiopen_r2_test";
    private static final long NOW = 1_766_830_000L;

    private final WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(
            SECRET, 300, Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC));

    private static byte[] body(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private int statusOf(byte[] body, String header) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> verifier.verify(body, header));
        return e.getStatusCode().value();
    }

    @Test
    void validSignaturePasses() {
        byte[] b = body("{\"id\":\"evt_1\"}");
        assertDoesNotThrow(() -> verifier.verify(b, verifier.headerFor(NOW, b)));
    }

    /** Independent check of the maths: HMAC-SHA256("secret", "<t>.<body>") computed here by hand. */
    @Test
    void signatureMatchesTheDocumentedFormula() throws Exception {
        byte[] b = body("{\"id\":\"evt_1\"}");
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String expected = java.util.HexFormat.of().formatHex(
                mac.doFinal((NOW + ".{\"id\":\"evt_1\"}").getBytes(StandardCharsets.UTF_8)));

        assertEquals(expected, verifier.sign(NOW, b));
    }

    @Test
    void signatureMadeWithAnotherSecretIsRejected() {
        byte[] b = body("{\"id\":\"evt_1\"}");
        WebhookSignatureVerifier attacker = new WebhookSignatureVerifier(
                "whsec_guess", 300, Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC));

        assertEquals(401, statusOf(b, attacker.headerFor(NOW, b)));
    }

    @Test
    void changedBodyIsRejected() {
        String header = verifier.headerFor(NOW, body("{\"amount\":100}"));

        assertEquals(401, statusOf(body("{\"amount\":999}"), header));
    }

    @Test
    void changedTimestampInHeaderIsRejected() {
        byte[] b = body("{}");
        String sig = verifier.sign(NOW, b);

        assertEquals(401, statusOf(b, "t=" + (NOW + 1) + ",v1=" + sig));
    }

    @Test
    void missingOrBlankHeaderIsRejected() {
        assertEquals(401, statusOf(body("{}"), null));
        assertEquals(401, statusOf(body("{}"), "  "));
    }

    @Test
    void malformedHeadersAreRejected() {
        assertEquals(401, statusOf(body("{}"), "garbage"));
        assertEquals(401, statusOf(body("{}"), "t=abc,v1=ff"));        // t is not a number
        assertEquals(401, statusOf(body("{}"), "v1=ff"));              // no t
        assertEquals(401, statusOf(body("{}"), "t=" + NOW));           // no v1
        assertEquals(401, statusOf(body("{}"), "t=" + NOW + ",v1="));  // empty v1
    }

    @Test
    void oldGenuineSignatureIsAReplayAndIsRejected() {
        byte[] b = body("{}");
        long oneHourAgo = NOW - 3600;

        assertEquals(401, statusOf(b, verifier.headerFor(oneHourAgo, b)));
    }

    @Test
    void timestampFromTheFarFutureIsRejected() {
        byte[] b = body("{}");

        assertEquals(401, statusOf(b, verifier.headerFor(NOW + 3600, b)));
    }

    @Test
    void edgeOfTheToleranceWindowStillPasses() {
        byte[] b = body("{}");

        assertDoesNotThrow(() -> verifier.verify(b, verifier.headerFor(NOW - 300, b)));
        assertEquals(401, statusOf(b, verifier.headerFor(NOW - 301, b)));
    }

    @Test
    void anyOfSeveralV1ValuesMayMatch() {
        byte[] b = body("{}");
        String good = verifier.sign(NOW, b);

        assertDoesNotThrow(() ->
                verifier.verify(b, "t=" + NOW + ",v1=deadbeef,v1=" + good));
    }

    @Test
    void uppercaseHexIsAccepted() {
        byte[] b = body("{}");

        assertDoesNotThrow(() ->
                verifier.verify(b, "t=" + NOW + ",v1=" + verifier.sign(NOW, b).toUpperCase()));
    }
}
