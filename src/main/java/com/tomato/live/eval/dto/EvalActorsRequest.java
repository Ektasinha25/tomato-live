package com.tomato.live.eval.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Body of POST /api/eval/actors  (exact shape from the contest brief):
 *
 * {
 *   "riders": 3, "restaurants": 1, "customers": 2,
 *   "near": {"lat": 18.5204, "lng": 73.8567},
 *   "rider_capacity": 2
 * }
 *
 * Every number is optional (missing = 0). "admins" is our own extra field so
 * that an admin can be created too; the evaluator simply doesn't send it.
 * The limit of 50 per kind stops anyone filling the database by accident.
 */
public record EvalActorsRequest(

        @Min(0) @Max(50) Integer riders,
        @Min(0) @Max(50) Integer restaurants,
        @Min(0) @Max(50) Integer customers,
        @Min(0) @Max(50) Integer admins,

        @Valid Near near,

        // The JSON name uses an underscore, the Java name uses camelCase.
        @JsonProperty("rider_capacity")
        @Min(1) @Max(20) Integer riderCapacity
) {

    public record Near(
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng
    ) {}
}
