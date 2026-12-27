package com.tomato.live.tracking.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.live.order.enums.OrderStatus;

import java.time.Instant;

/**
 * The JSON inside every live-tracking event. Every event carries the SAME
 * fields, so a client needs only one parser. Fields that do not apply yet
 * are null (for example the position before a rider has accepted).
 *
 *   {
 *     "order_id": 42, "status": "PICKED_UP", "rider_id": 31,
 *     "lat": 18.5301, "lng": 73.8602,
 *     "eta_seconds": 540, "distance_km": 2.7,
 *     "timestamp": "2026-12-27T10:15:30Z"
 *   }
 */
public record TrackingEvent(
        @JsonProperty("order_id") Long orderId,
        OrderStatus status,
        @JsonProperty("rider_id") Long riderId,
        Double lat,                                     // the RIDER's position
        Double lng,
        @JsonProperty("eta_seconds") Long etaSeconds,   // time left until delivery
        @JsonProperty("distance_km") Double distanceKm, // distance the rider still has to cover
        Instant timestamp
) {}
