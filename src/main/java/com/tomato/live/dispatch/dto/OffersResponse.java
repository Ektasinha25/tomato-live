package com.tomato.live.dispatch.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * Body of GET /api/riders/{id}/offers  (shape from the contest brief):
 *
 *   { "offers": [ { "offer_id": 7, "order_id": 42, "expires_at": "..." } ] }
 *
 * expires_at is our own extra: it tells the rider how long is left to accept.
 */
public record OffersResponse(List<OfferItem> offers) {

    public record OfferItem(
            @JsonProperty("offer_id") Long offerId,
            @JsonProperty("order_id") Long orderId,
            @JsonProperty("expires_at") Instant expiresAt
    ) {}
}
