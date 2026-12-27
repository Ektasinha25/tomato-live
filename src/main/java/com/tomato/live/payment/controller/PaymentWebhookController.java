package com.tomato.live.payment.controller;

import com.tomato.live.payment.dto.WebhookResponse;
import com.tomato.live.payment.service.PaymentWebhookService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Payments", description = "Webhook called by the (mock) payment provider")
@RestController
@RequestMapping("/api/payments")
public class PaymentWebhookController {

    private final PaymentWebhookService webhookService;

    public PaymentWebhookController(PaymentWebhookService webhookService) {
        this.webhookService = webhookService;
    }

    // POST /api/payments/webhook
    @Operation(
            summary = "Payment provider webhook (payment.succeeded)",
            description = "Called by the payment provider, not by users, so there is no JWT: the request "
                    + "proves itself with the header X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "
                    + "\"<t>.<raw body>\")>. Forged signatures and timestamps more than 5 minutes off are "
                    + "rejected (401). The same event id sent again is acknowledged (200, result=duplicate) "
                    + "but changes nothing. A succeeded payment marks the order as paid; the restaurant can "
                    + "accept an order only after that.")
    @SecurityRequirements   // no bearer token for this endpoint
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Event handled: processed, duplicate, already_paid, order_cancelled or ignored"),
            @ApiResponse(responseCode = "400", description = "Body is not valid JSON, a field is missing, or the amount is below the order total"),
            @ApiResponse(responseCode = "401", description = "Missing or malformed X-Signature, wrong signature, or timestamp too old / too far in the future"),
            @ApiResponse(responseCode = "404", description = "No such order")
    })
    @PostMapping("/webhook")
    public ResponseEntity<WebhookResponse> webhook(
            // The RAW bytes: the signature is computed over them, so they must not be re-encoded.
            @RequestBody byte[] rawBody,
            @RequestHeader(value = "X-Signature", required = false) String signature) {

        return ResponseEntity.ok(webhookService.handle(rawBody, signature));
    }
}
