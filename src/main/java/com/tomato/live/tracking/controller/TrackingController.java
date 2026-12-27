package com.tomato.live.tracking.controller;

import com.tomato.live.tracking.service.TrackingService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Tag(name = "Live tracking", description = "Watch an order and its rider in real time (Server-Sent Events)")
@RestController
@RequestMapping("/api/orders")
public class TrackingController {

    private final TrackingService trackingService;

    public TrackingController(TrackingService trackingService) {
        this.trackingService = trackingService;
    }

    // GET /api/orders/{id}/track      (the connection stays open)
    @Operation(
            summary = "Watch an order live (SSE stream)",
            description = "The customer who placed the order (or an admin) opens this once and keeps it open. "
                    + "The first message is a 'snapshot' of the current state. After that the server pushes "
                    + "'location' events whenever the rider moves and 'status' events whenever the order "
                    + "changes. Every event is JSON: order_id, status, rider_id, lat, lng, eta_seconds, "
                    + "distance_km, timestamp. The stream ends by itself after DELIVERED or CANCELLED. "
                    + "Send the usual Authorization: Bearer header. (Swagger UI cannot show a live stream; "
                    + "use curl -N or a small script - see the M5 PDF.)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The event stream"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid token"),
            @ApiResponse(responseCode = "404", description = "Order not found (or not yours)")
    })
    @GetMapping("/{id}/track")
    public SseEmitter track(@PathVariable Long id, Authentication authentication) {

        // The return type SseEmitter tells Spring: keep the answer open and let
        // the emitter write into it later. The request thread is freed at once.
        return trackingService.subscribe(id, authentication.getName());
    }
}
