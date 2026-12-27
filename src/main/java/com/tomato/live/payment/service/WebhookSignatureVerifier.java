package com.tomato.live.payment.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Proves that a webhook really comes from the payment provider.
 *
 * The provider and we share a secret (whsec_...). For every webhook the
 * provider computes
 *
 *      signature = HMAC-SHA256( secret,  "<t>.<raw body>" )        (as hex)
 *
 * and sends  X-Signature: t=<unix seconds>,v1=<signature>.
 * We recompute it from the body we received. Anybody who does not know the
 * secret cannot produce a matching value, so a forged webhook fails here.
 *
 * Two attacks are covered:
 *   FORGERY  - made-up or edited body        -> the signature does not match
 *   REPLAY   - an old, genuine webhook re-sent -> its timestamp "t" is too old
 * (Replay of a RECENT genuine event is handled later, by remembering event ids.)
 */
@Component
public class WebhookSignatureVerifier {

    private static final String HMAC = "HmacSHA256";

    private final byte[] secret;
    private final long toleranceSeconds;
    private final Clock clock;

    public WebhookSignatureVerifier(
            @Value("${app.payments.webhook-secret}") String secret,
            @Value("${app.payments.webhook-tolerance-seconds:300}") long toleranceSeconds,
            Clock clock) {

        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.toleranceSeconds = toleranceSeconds;
        this.clock = clock;
    }

    /** Throws 401 unless the header is a valid, fresh signature of exactly these bytes. */
    public void verify(byte[] rawBody, String signatureHeader) {

        if (signatureHeader == null || signatureHeader.isBlank()) {
            throw unauthorized("Missing X-Signature header");
        }

        // Header looks like:  t=1766830000,v1=ab12...   (v1 may appear more than once)
        Long timestamp = null;
        List<String> signatures = new ArrayList<>();

        for (String part : signatureHeader.split(",")) {
            String[] keyAndValue = part.trim().split("=", 2);
            if (keyAndValue.length != 2) {
                continue;
            }
            if (keyAndValue[0].equals("t")) {
                try {
                    timestamp = Long.parseLong(keyAndValue[1].trim());
                } catch (NumberFormatException e) {
                    throw unauthorized("Malformed X-Signature header");
                }
            } else if (keyAndValue[0].equals("v1")) {
                signatures.add(keyAndValue[1].trim().toLowerCase());
            }
        }

        if (timestamp == null || signatures.isEmpty()) {
            throw unauthorized("Malformed X-Signature header");
        }

        // 1. Is the signature genuine? (checked FIRST, so strangers learn nothing else)
        String expected = sign(timestamp, rawBody);
        boolean matches = false;
        for (String candidate : signatures) {
            // isEqual takes the same time however many characters match, so an
            // attacker cannot guess the signature one character at a time.
            matches |= MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    candidate.getBytes(StandardCharsets.UTF_8));
        }
        if (!matches) {
            throw unauthorized("Invalid webhook signature");
        }

        // 2. Is it fresh? A genuine but old request is a replay.
        long ageSeconds = clock.instant().getEpochSecond() - timestamp;
        if (Math.abs(ageSeconds) > toleranceSeconds) {
            throw unauthorized("Webhook timestamp is outside the allowed window of "
                    + toleranceSeconds + " seconds");
        }
    }

    /**
     * Computes the hex signature for a timestamp and body. The mock payment
     * provider and the tests use it too, so the maths exists only once.
     */
    public String sign(long timestamp, byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(secret, HMAC));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            mac.update(rawBody);
            return HexFormat.of().formatHex(mac.doFinal());
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }

    /** The full header value for a body: "t=...,v1=...". */
    public String headerFor(long timestamp, byte[] rawBody) {
        return "t=" + timestamp + ",v1=" + sign(timestamp, rawBody);
    }

    private ResponseStatusException unauthorized(String message) {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, message);
    }
}
