package com.tomato.live.rider.controller;

import com.tomato.live.rider.dto.LocationResponse;
import com.tomato.live.rider.dto.LocationUpdateRequest;
import com.tomato.live.rider.service.RiderLocationService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Rider location", description = "Riders send their position; the server tracks who is online")
@RestController
@RequestMapping("/api/riders")
public class RiderController {

    private final RiderLocationService locationService;

    public RiderController(RiderLocationService locationService) {
        this.locationService = locationService;
    }

    // POST /api/riders/{id}/location     body: { "lat": 18.52, "lng": 73.85 }
    @Operation(
            summary = "Send the rider's current position (a 'ping')",
            description = "Rider only, and only for their own id. Riders should ping about every "
                    + "5 seconds. A rider who sends nothing for 60 seconds is treated as offline; "
                    + "the next ping brings them back online.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Position stored"),
            @ApiResponse(responseCode = "400", description = "lat/lng missing or out of range"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid token"),
            @ApiResponse(responseCode = "403", description = "Not a rider, or the id is not your own")
    })
    @PostMapping("/{id}/location")
    public ResponseEntity<LocationResponse> updateLocation(
            @PathVariable Long id,
            @Valid @RequestBody LocationUpdateRequest request,
            Authentication authentication) {

        // Who is calling? Always taken from the JWT, never from the body.
        LocationResponse response = locationService.updateLocation(
                id, authentication.getName(), request.lat(), request.lng());

        return ResponseEntity.ok(response);
    }

    // GET /api/riders/{id}/location
    @Operation(
            summary = "Read the rider's own last known position",
            description = "Shows lat/lng, when it was last updated, and whether the rider is "
                    + "still online (pinged within the last 60 seconds).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The last known position"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid token"),
            @ApiResponse(responseCode = "403", description = "Not a rider, or the id is not your own"),
            @ApiResponse(responseCode = "404", description = "No position known for this rider")
    })
    @GetMapping("/{id}/location")
    public ResponseEntity<LocationResponse> getLocation(
            @PathVariable Long id,
            Authentication authentication) {

        return ResponseEntity.ok(locationService.getLocation(id, authentication.getName()));
    }
}
