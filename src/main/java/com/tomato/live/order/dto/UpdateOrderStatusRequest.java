
package com.tomato.live.order.dto;

import com.tomato.live.order.enums.OrderStatus;

import jakarta.validation.constraints.NotNull;

/**
 * The JSON body of POST /api/orders/{id}/status
 *
 * Example:  { "status": "ACCEPTED" }
 *
 * This class only RECEIVES the new status. It does not decide whether the
 * change is allowed - the service does that.
 */
public record UpdateOrderStatusRequest(

        @NotNull(message = "Order status is required")
        OrderStatus status

) {}
