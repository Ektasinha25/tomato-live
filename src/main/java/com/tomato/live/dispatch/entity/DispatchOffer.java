package com.tomato.live.dispatch.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One row = one question we asked one rider about one order.
 *
 * An order can have SEVERAL rows over time (rider A ignored it, so we asked
 * rider B), but never more than one PENDING row at the same moment.
 * That rule is what stops two riders from being offered the same order.
 */
@Entity
@Table(
    name = "dispatch_offers",
    indexes = {
        @Index(name = "idx_offer_rider_status", columnList = "rider_id, status"),
        @Index(name = "idx_offer_order_status", columnList = "order_id, status")
    }
)
public class DispatchOffer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "rider_id", nullable = false)
    private Long riderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OfferStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    // After this moment the rider may no longer accept.
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected DispatchOffer() {
        // Required by JPA
    }

    public DispatchOffer(Long orderId, Long riderId, Instant createdAt, Instant expiresAt) {
        this.orderId = orderId;
        this.riderId = riderId;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.status = OfferStatus.PENDING;
    }

    public Long getId() { return id; }
    public Long getOrderId() { return orderId; }
    public Long getRiderId() { return riderId; }
    public OfferStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }

    public void markAccepted() { this.status = OfferStatus.ACCEPTED; }
    public void markExpired()  { this.status = OfferStatus.EXPIRED; }
}
