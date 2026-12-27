package com.tomato.live.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One row per payment event we have already processed.
 *
 * The PRIMARY KEY is the event id that the payment provider put in the webhook.
 * A primary key can only exist once, so "have we seen this event before?" is
 * answered by the database itself - that is the idempotency guarantee.
 */
@Entity
@Table(name = "payment_events")
public class PaymentEvent {

    @Id
    @Column(name = "id", length = 100)
    private String id;                         // the provider's event id, e.g. "evt_123"

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    protected PaymentEvent() {
        // Required by JPA
    }

    public PaymentEvent(String id, Long orderId, BigDecimal amount, Instant receivedAt) {
        this.id = id;
        this.orderId = orderId;
        this.amount = amount;
        this.receivedAt = receivedAt;
    }

    public String getId() { return id; }
    public Long getOrderId() { return orderId; }
    public BigDecimal getAmount() { return amount; }
    public Instant getReceivedAt() { return receivedAt; }
}
