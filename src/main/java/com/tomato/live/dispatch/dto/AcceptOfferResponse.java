package com.tomato.live.dispatch.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Body of POST /api/riders/{id}/offers/{offerId}/accept - "yes, it is yours". */
public record AcceptOfferResponse(
        @JsonProperty("offer_id") Long offerId,
        @JsonProperty("order_id") Long orderId,
        @JsonProperty("rider_id") Long riderId,
        String status               // always "ACCEPTED"
) {}
