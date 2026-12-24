
package com.tomato.live.order.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record CreateOrderRequest(

        @NotNull(message = "Restaurant ID is required")
        @Positive(message = "Restaurant ID must be positive")
        Long restaurantId,

        @NotNull(message = "Delivery latitude is required")
        @DecimalMin(value = "-90.0")
        @DecimalMax(value = "90.0")
        BigDecimal deliveryLatitude,

        @NotNull(message = "Delivery longitude is required")
        @DecimalMin(value = "-180.0")
        @DecimalMax(value = "180.0")
        BigDecimal deliveryLongitude,

        @NotNull(message = "Order total is required")
        @DecimalMin(value = "0.01", message = "Order total must be greater than zero")
        BigDecimal total

) {}
