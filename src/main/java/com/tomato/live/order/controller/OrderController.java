
package com.tomato.live.order.controller;

import com.tomato.live.order.dto.CreateOrderRequest;
import com.tomato.live.order.dto.OrderResponse;
import com.tomato.live.order.service.OrderService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request,
            Authentication authentication) {

        String customerEmail = authentication.getName();

        OrderResponse response = orderService.createOrder(
                customerEmail,
                idempotencyKey,
                request
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }
    
    @GetMapping("/{id}")
    public ResponseEntity<OrderResponse> getOrderById(
            @PathVariable Long id,
            Authentication authentication) {

        OrderResponse response = orderService.getOrderById(
                id,
                authentication.getName()
        );

        return ResponseEntity.ok(response);
    }
}
