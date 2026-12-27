package com.tomato.live.rider.dto;

import com.tomato.live.rider.store.RiderLocation;

import java.time.Instant;

/** What the API says about a rider's position. */
public record LocationResponse(
        long riderId,
        double lat,
        double lng,
        boolean online,       // false once the rider has been silent for 60 s
        Instant lastSeen      // time of the last ping
) {

    public static LocationResponse from(RiderLocation location) {
        return new LocationResponse(
                location.riderId(), location.lat(), location.lng(),
                location.online(), location.lastSeen());
    }
}
