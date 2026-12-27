package com.tomato.live.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomato.live.payment.dto.WebhookResponse;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import org.mockito.Mockito;

import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the webhook "front door": signature first, then JSON checks, then the payment service.
 * The signature check is REAL here; only PaymentService is a fake.
 */
class PaymentWebhookServiceTest {

    private static final long NOW = 1_766_830_000L;

    private final WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(
            "whsec_aiopen_r2_test", 300, Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC));
    private final PaymentService paymentService = Mockito.mock(PaymentService.class);
    private final PaymentWebhookService service =
            new PaymentWebhookService(verifier, paymentService, JsonMapper.builder().build());

    private WebhookResponse send(String json) {
        byte[] raw = json.getBytes(StandardCharsets.UTF_8);
        return service.handle(raw, verifier.headerFor(NOW, raw));
    }

    private int statusOfSigned(String json) {
        return assertThrows(ResponseStatusException.class, () -> send(json)).getStatusCode().value();
    }

    private static final String GOOD =
            "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":42,\"amount\":250.00}}";

    @Test
    void validEventIsPassedToThePaymentService() {
        when(paymentService.recordSuccessfulPayment(anyString(), anyLong(), any()))
                .thenReturn(PaymentService.Result.PROCESSED);

        WebhookResponse r = send(GOOD);

        assertEquals("processed", r.result());
        assertEquals(true, r.received());
        verify(paymentService).recordSuccessfulPayment(eq("evt_1"), eq(42L), eq(new BigDecimal("250.00")));
    }

    @Test
    void duplicateResultIsReportedAsDuplicate() {
        when(paymentService.recordSuccessfulPayment(anyString(), anyLong(), any()))
                .thenReturn(PaymentService.Result.DUPLICATE);

        assertEquals("duplicate", send(GOOD).result());
    }

    @Test
    void forgedSignatureNeverReachesThePaymentService() {
        byte[] raw = GOOD.getBytes(StandardCharsets.UTF_8);

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () ->
                service.handle(raw, "t=" + NOW + ",v1=" + "0".repeat(64)));

        assertEquals(401, e.getStatusCode().value());
        verify(paymentService, never()).recordSuccessfulPayment(anyString(), anyLong(), any());
    }

    @Test
    void bodyChangedAfterSigningIsRejected() {
        byte[] original = GOOD.getBytes(StandardCharsets.UTF_8);
        String header = verifier.headerFor(NOW, original);
        byte[] tampered = GOOD.replace("250.00", "1.00").getBytes(StandardCharsets.UTF_8);

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () ->
                service.handle(tampered, header));

        assertEquals(401, e.getStatusCode().value());
    }

    @Test
    void otherEventTypesAreAcknowledgedAndIgnored() {
        WebhookResponse r = send("{\"id\":\"evt_2\",\"type\":\"payment.failed\",\"data\":{\"order_id\":42,\"amount\":250}}");

        assertEquals("ignored", r.result());
        verify(paymentService, never()).recordSuccessfulPayment(anyString(), anyLong(), any());
    }

    @Test
    void signedButMalformedJsonIs400() {
        assertEquals(400, statusOfSigned("this is not json"));
        assertEquals(400, statusOfSigned(""));
    }

    @Test
    void missingFieldsAre400() {
        assertEquals(400, statusOfSigned("{\"type\":\"payment.succeeded\",\"data\":{\"order_id\":42,\"amount\":250}}"));   // no id
        assertEquals(400, statusOfSigned("{\"id\":\"e\",\"data\":{\"order_id\":42,\"amount\":250}}"));                    // no type
        assertEquals(400, statusOfSigned("{\"id\":\"e\",\"type\":\"payment.succeeded\"}"));                               // no data
        assertEquals(400, statusOfSigned("{\"id\":\"e\",\"type\":\"payment.succeeded\",\"data\":{\"amount\":250}}"));     // no order_id
        assertEquals(400, statusOfSigned("{\"id\":\"e\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":42}}"));    // no amount
    }

    @Test
    void zeroOrNegativeAmountIs400() {
        assertEquals(400, statusOfSigned("{\"id\":\"e\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":42,\"amount\":0}}"));
        assertEquals(400, statusOfSigned("{\"id\":\"e\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":42,\"amount\":-5}}"));
    }

    @Test
    void wrongTypeOfFieldIs400() {
        assertEquals(400, statusOfSigned("{\"id\":\"e\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"abc\",\"amount\":250}}"));
    }

    @Test
    void overlongEventIdIs400() {
        assertEquals(400, statusOfSigned("{\"id\":\"" + "x".repeat(101)
                + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":42,\"amount\":250}}"));
    }
}
