package com.tomato.live.eval.controller;

import com.tomato.live.eval.dto.SimulatePaymentRequest;
import com.tomato.live.order.entity.Order;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.payment.dto.WebhookResponse;
import com.tomato.live.payment.service.PaymentWebhookService;
import com.tomato.live.payment.service.WebhookSignatureVerifier;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The MOCK PAYMENT PROVIDER (only exists when app.eval.enabled=true).
 *
 * In real life the payment company calls our webhook after the customer pays.
 * Here you call this endpoint instead and it plays the provider: it builds a
 * "payment.succeeded" event, SIGNS it with the shared secret exactly like the
 * real provider would, and passes it to the very same code the real webhook
 * uses. So the whole signature + idempotency path is exercised.
 */
@Tag(name = "Evaluation helpers", description = "Only available when the EVAL_ENABLED flag is on")
@ConditionalOnProperty(name = "app.eval.enabled", havingValue = "true")
@RestController
@RequestMapping("/api/eval")
public class MockPaymentController {

    private final OrderRepository orderRepository;
    private final WebhookSignatureVerifier verifier;
    private final PaymentWebhookService webhookService;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public MockPaymentController(
            OrderRepository orderRepository,
            WebhookSignatureVerifier verifier,
            PaymentWebhookService webhookService,
            JsonMapper jsonMapper,
            Clock clock) {

        this.orderRepository = orderRepository;
        this.verifier = verifier;
        this.webhookService = webhookService;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Operation(
            summary = "Mock payment provider: pay an order",
            description = "Acts as the payment provider: builds a signed payment.succeeded webhook for the "
                    + "order and delivers it to the real webhook logic. Needs a JWT (any user). Leave amount "
                    + "out to pay the full total. Send the same event_id twice to see the replay being ignored.")
    @PostMapping("/payments/simulate")
    public ResponseEntity<WebhookResponse> simulate(@Valid @RequestBody SimulatePaymentRequest request) {

        Order order = orderRepository.findById(request.orderId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        BigDecimal amount = request.amount() != null ? request.amount() : order.getTotal();
        String eventId = (request.eventId() != null && !request.eventId().isBlank())
                ? request.eventId()
                : "evt_mock_" + UUID.randomUUID();

        // 1. The event, in the shape the provider sends.
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("order_id", order.getId());
        data.put("amount", amount);

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("id", eventId);
        event.put("type", "payment.succeeded");
        event.put("data", data);

        byte[] rawBody = jsonMapper.writeValueAsString(event).getBytes(StandardCharsets.UTF_8);

        // 2. Sign it, like the provider does.
        String header = verifier.headerFor(clock.instant().getEpochSecond(), rawBody);

        // 3. Deliver it to the same code the public webhook uses.
        return ResponseEntity.ok(webhookService.handle(rawBody, header));
    }
}
