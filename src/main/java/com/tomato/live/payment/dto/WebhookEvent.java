package com.tomato.live.payment.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * The JSON body the payment provider sends (shape from the contest brief):
 *
 *   { "id": "evt_123", "type": "payment.succeeded",
 *     "data": { "order_id": 42, "amount": 250.00 } }
 *
 * Every field may be missing in a bad request, so nothing is trusted here:
 * PaymentWebhookService checks them one by one.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WebhookEvent(String id, String type, Data data) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Data(
            @JsonProperty("order_id") Long orderId,
            BigDecimal amount
    ) {}
}
