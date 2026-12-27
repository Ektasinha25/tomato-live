package com.tomato.live.rider.dto;

import com.fasterxml.jackson.annotation.JsonAlias;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/**
 * Body of POST /api/riders/{id}/location
 *
 *     { "lat": 18.5204, "lng": 73.8567 }
 *
 * "latitude" / "longitude" (or "lon") are also accepted, so a client that
 * spells the names out in full still works.
 *
 * There is deliberately no timestamp: we use OUR clock, because a phone's
 * clock can be wrong.
 */
public record LocationUpdateRequest(

        @JsonAlias("latitude")
        @NotNull(message = "lat is required")
        @DecimalMin(value = "-90", message = "lat must be between -90 and 90")
        @DecimalMax(value = "90", message = "lat must be between -90 and 90")
        Double lat,

        @JsonAlias({"longitude", "lon"})
        @NotNull(message = "lng is required")
        @DecimalMin(value = "-180", message = "lng must be between -180 and 180")
        @DecimalMax(value = "180", message = "lng must be between -180 and 180")
        Double lng
) {}
