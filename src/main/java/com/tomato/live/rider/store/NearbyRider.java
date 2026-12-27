package com.tomato.live.rider.store;

/** One result of "which online riders are near this point?" */
public record NearbyRider(
        long riderId,
        double distanceKm
) {}
