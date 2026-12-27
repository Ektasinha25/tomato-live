package com.tomato.live.rider.controller;

import com.tomato.live.rider.service.RiderLocationService;
import com.tomato.live.rider.store.NearbyRider;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Rider location", description = "Riders send their position; the server tracks who is online")
@RestController
@RequestMapping("/api/admin/riders")
public class AdminRiderController {

    private final RiderLocationService locationService;

    public AdminRiderController(RiderLocationService locationService) {
        this.locationService = locationService;
    }

    // GET /api/admin/riders/nearby?lat=18.52&lng=73.85&radiusKm=3&limit=10
    @Operation(
            summary = "Find the nearest ONLINE riders around a point",
            description = "Admin only. Nearest first. Riders who have been silent for 60 seconds "
                    + "are never returned. This is the same query the dispatch step will use "
                    + "to pick a rider for a READY order.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Riders, nearest first (may be empty)"),
            @ApiResponse(responseCode = "400", description = "Missing or invalid lat / lng / radiusKm / limit"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid token"),
            @ApiResponse(responseCode = "403", description = "Caller is not an admin")
    })
    @GetMapping("/nearby")
    public ResponseEntity<List<NearbyRider>> nearby(
            @RequestParam Double lat,
            @RequestParam Double lng,
            @RequestParam(defaultValue = "3") double radiusKm,
            @RequestParam(defaultValue = "10") int limit) {

        return ResponseEntity.ok(locationService.findNearbyRiders(lat, lng, radiusKm, limit));
    }
}
