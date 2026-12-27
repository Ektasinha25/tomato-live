
package com.tomato.live.order.controller;

import com.tomato.live.order.dto.CreateOrderRequest;
import com.tomato.live.order.dto.OrderResponse;
import com.tomato.live.order.dto.UpdateOrderStatusRequest;
import com.tomato.live.order.service.OrderService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Orders", description = "Create orders, change their status, read them")
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @Operation(
            summary = "Create an order (idempotent)",
            description = "Customer only. Send a unique Idempotency-Key header. "
                    + "Repeating the request with the same key returns the SAME order "
                    + "instead of creating a duplicate.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Order created (or the existing order for this key)"),
            @ApiResponse(responseCode = "400", description = "Validation error, missing Idempotency-Key, or the user is not a restaurant"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid token"),
            @ApiResponse(responseCode = "403", description = "Caller is not a customer"),
            @ApiResponse(responseCode = "404", description = "Restaurant not found")
    })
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
    
    // POST /api/orders/{id}/status   body: { "status": "ACCEPTED" }
    @Operation(
            summary = "Change an order's status",
            description = "Lifecycle: PLACED -> ACCEPTED -> READY -> PICKED_UP -> DELIVERED. "
                    + "Cancel is allowed only from PLACED or ACCEPTED. "
                    + "ACCEPTED/READY: the owning restaurant. CANCELLED: the customer who placed "
                    + "it or the owning restaurant. PICKED_UP/DELIVERED: the rider who accepted the order. "
                    + "Admins may make any change the lifecycle allows.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Status changed; returns the updated order"),
            @ApiResponse(responseCode = "400", description = "Missing or invalid status value"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid token"),
            @ApiResponse(responseCode = "403", description = "This user may not make this change"),
            @ApiResponse(responseCode = "404", description = "Order not found"),
            @ApiResponse(responseCode = "409", description = "Not allowed by the order lifecycle (skip, backwards, repeat, or order already final)")
    })
    @PostMapping("/{id}/status")
    public ResponseEntity<OrderResponse> updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateOrderStatusRequest request,
            Authentication authentication) {

        // Who is calling? Always taken from the JWT, never from the body.
        OrderResponse response = orderService.updateStatus(
                id,
                authentication.getName(),
                request.status()
        );

        return ResponseEntity.ok(response);
    }

    @Operation(
            summary = "Get an order",
            description = "Returns the order only if it belongs to the logged-in customer.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The order"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid token"),
            @ApiResponse(responseCode = "404", description = "Order not found (or not yours)")
    })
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
