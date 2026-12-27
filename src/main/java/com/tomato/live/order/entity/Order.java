
package com.tomato.live.order.entity;

import com.tomato.live.order.enums.OrderStatus;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "orders",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_order_customer_idempotency",
            columnNames = {"customer_id", "idempotency_key"}
        )
    }
)
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "restaurant_id", nullable = false)
    private Long restaurantId;

    @Column(name = "delivery_latitude", nullable = false)
    private BigDecimal deliveryLatitude;

    @Column(name = "delivery_longitude", nullable = false)
    private BigDecimal deliveryLongitude;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal total;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    // The rider who accepted this order. NULL until a rider says yes.
    // (Set by dispatch only - see OfferService.accept.)
    @Column(name = "rider_id")
    private Long riderId;

    // Payment (M6). Both stay NULL until a verified "payment succeeded" webhook arrives.
    // They are nullable on purpose: old rows in the table have no value for them.
    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "paid_amount", precision = 10, scale = 2)
    private BigDecimal paidAmount;

    protected Order() {
        // Required by JPA
    }

    public Order(
            Long customerId,
            Long restaurantId,
            BigDecimal deliveryLatitude,
            BigDecimal deliveryLongitude,
            BigDecimal total,
            String idempotencyKey) {

        this.customerId = customerId;
        this.restaurantId = restaurantId;
        this.deliveryLatitude = deliveryLatitude;
        this.deliveryLongitude = deliveryLongitude;
        this.total = total;
        this.idempotencyKey = idempotencyKey;
        this.status = OrderStatus.PLACED;
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public Long getRestaurantId() {
        return restaurantId;
    }

    public BigDecimal getDeliveryLatitude() {
        return deliveryLatitude;
    }

    public BigDecimal getDeliveryLongitude() {
        return deliveryLongitude;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public Long getRiderId() {
        return riderId;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public BigDecimal getPaidAmount() {
        return paidAmount;
    }

    public boolean isPaid() {
        return paidAt != null;
    }

    public void markPaid(BigDecimal amount, Instant when) {
        this.paidAmount = amount;
        this.paidAt = when;
    }

    public void updateStatus(OrderStatus status) {
        this.status = status;
    }

    public void assignRider(Long riderId) {
        this.riderId = riderId;
    }
}
