
package com.tomato.live.order.dto;

import com.tomato.live.order.enums.OrderStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record OrderResponse(

        Long id,
        Long restaurantId,
        BigDecimal total,
        OrderStatus status,
        LocalDateTime createdAt,
        Long riderId,         // null until a rider has accepted the order
        boolean paid          // true once the payment webhook has confirmed the payment

) {}
