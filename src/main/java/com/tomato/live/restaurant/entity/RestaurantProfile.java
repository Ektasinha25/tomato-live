package com.tomato.live.restaurant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Where a restaurant is on the map.
 *
 * Dispatch needs this: "the nearest rider" means nearest to the place the
 * food is picked up, which is the restaurant. One row per restaurant; the
 * primary key IS the restaurant's user id (same idea as RiderProfile).
 *
 * A restaurant without a row is not an error: dispatch then falls back to
 * the delivery address (see DispatchService.pickupPointOf).
 */
@Entity
@Table(name = "restaurant_profiles")
public class RestaurantProfile {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(nullable = false)
    private double latitude;

    @Column(nullable = false)
    private double longitude;

    protected RestaurantProfile() {
        // Required by JPA
    }

    public RestaurantProfile(Long userId, double latitude, double longitude) {
        this.userId = userId;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public Long getUserId() { return userId; }
    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }
}
