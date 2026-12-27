package com.tomato.live.eval.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/**
 * Body for the mock payment provider.
 *   order_id  the order that was "paid"
 *   amount    optional; if you leave it out, the order's full total is used
 *   event_id  optional; give the same id twice to try a replay
 */
public record SimulatePaymentRequest(

        @NotNull(message = "order_id is required")
        @JsonProperty("order_id")
        Long orderId,

        @Positive(message = "amount must be positive")
        BigDecimal amount,

        @JsonProperty("event_id")
        String eventId

) {}
