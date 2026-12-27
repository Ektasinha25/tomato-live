package com.tomato.live.payment.service;

import com.tomato.live.payment.dto.WebhookEvent;
import com.tomato.live.payment.dto.WebhookResponse;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The front door for a webhook, in the order that matters:
 *
 *   1. verify the signature       (forged / replayed-by-age  -> 401)
 *   2. read the JSON              (malformed                 -> 400)
 *   3. act on the event           (PaymentService)
 *
 * The signature is checked on the RAW bytes exactly as they arrived. If we
 * parsed first and re-wrote the JSON, even a changed space would break it.
 */
@Service
public class PaymentWebhookService {

    static final String PAYMENT_SUCCEEDED = "payment.succeeded";

    private final WebhookSignatureVerifier verifier;
    private final PaymentService paymentService;
    private final JsonMapper jsonMapper;

    public PaymentWebhookService(
            WebhookSignatureVerifier verifier,
            PaymentService paymentService,
            JsonMapper jsonMapper) {

        this.verifier = verifier;
        this.paymentService = paymentService;
        this.jsonMapper = jsonMapper;
    }

    public WebhookResponse handle(byte[] rawBody, String signatureHeader) {

        // 1. Nothing in the body is trusted until the signature has been checked.
        verifier.verify(rawBody, signatureHeader);

        // 2. Now it is safe to read.
        WebhookEvent event = parse(rawBody);

        if (event.id() == null || event.id().isBlank() || event.id().length() > 100) {
            throw badRequest("Webhook field 'id' is required (at most 100 characters)");
        }
        if (event.type() == null || event.type().isBlank()) {
            throw badRequest("Webhook field 'type' is required");
        }

        // A genuine event we do not act on (e.g. "payment.failed"): acknowledge it with 200
        // so the provider does not keep re-sending it.
        if (!PAYMENT_SUCCEEDED.equals(event.type())) {
            return WebhookResponse.of("ignored");
        }

        if (event.data() == null || event.data().orderId() == null) {
            throw badRequest("Webhook field 'data.order_id' is required");
        }
        if (event.data().amount() == null || event.data().amount().signum() <= 0) {
            throw badRequest("Webhook field 'data.amount' is required and must be positive");
        }

        // 3. Apply it.
        PaymentService.Result result = paymentService.recordSuccessfulPayment(
                event.id(), event.data().orderId(), event.data().amount());

        return WebhookResponse.of(result.text());
    }

    private WebhookEvent parse(byte[] rawBody) {
        try {
            WebhookEvent event = jsonMapper.readValue(rawBody, WebhookEvent.class);
            if (event == null) {
                throw badRequest("Webhook body is empty");
            }
            return event;
        } catch (JacksonException e) {
            throw badRequest("Webhook body is not valid JSON");
        }
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
