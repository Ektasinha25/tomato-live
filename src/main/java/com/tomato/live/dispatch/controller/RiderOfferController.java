package com.tomato.live.dispatch.controller;

import com.tomato.live.dispatch.dto.AcceptOfferResponse;
import com.tomato.live.dispatch.dto.OffersResponse;
import com.tomato.live.dispatch.service.OfferService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Dispatch offers", description = "Riders see the orders offered to them and accept within 30 seconds")
@RestController
@RequestMapping("/api/riders")
public class RiderOfferController {

    private final OfferService offerService;

    public RiderOfferController(OfferService offerService) {
        this.offerService = offerService;
    }

    // GET /api/riders/{id}/offers
    @Operation(
            summary = "List the offers waiting for this rider",
            description = "Rider only, and only for their own id. Shows offers that are still open "
                    + "(not answered, not expired). Poll this to find new orders.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The open offers (possibly an empty list)"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid token"),
            @ApiResponse(responseCode = "403", description = "Not a rider, or the id is not your own")
    })
    @GetMapping("/{id}/offers")
    public ResponseEntity<OffersResponse> listOffers(
            @PathVariable Long id,
            Authentication authentication) {

        return ResponseEntity.ok(offerService.listOpenOffers(id, authentication.getName()));
    }

    // POST /api/riders/{id}/offers/{offerId}/accept
    @Operation(
            summary = "Accept an offer",
            description = "Rider only, and only for their own id. Must happen within 30 seconds of the "
                    + "offer. Exactly one rider can win an order, and a rider can never hold more orders "
                    + "than their capacity. Repeating a successful accept returns the same answer.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The order is now yours"),
            @ApiResponse(responseCode = "401", description = "Missing or invalid token"),
            @ApiResponse(responseCode = "403", description = "Not a rider, or the id is not your own"),
            @ApiResponse(responseCode = "404", description = "No such offer for this rider"),
            @ApiResponse(responseCode = "409", description = "Offer expired / closed, order taken, or rider at full capacity")
    })
    @PostMapping("/{id}/offers/{offerId}/accept")
    public ResponseEntity<AcceptOfferResponse> accept(
            @PathVariable Long id,
            @PathVariable Long offerId,
            Authentication authentication) {

        return ResponseEntity.ok(offerService.accept(id, offerId, authentication.getName()));
    }
}
