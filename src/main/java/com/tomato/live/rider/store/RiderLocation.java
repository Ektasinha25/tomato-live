package com.tomato.live.rider.store;

import java.time.Instant;

/** A rider's last known position and whether they still count as online. */
public record RiderLocation(
        long riderId,
        double lat,
        double lng,
        Instant lastSeen,
        boolean online
) {}
