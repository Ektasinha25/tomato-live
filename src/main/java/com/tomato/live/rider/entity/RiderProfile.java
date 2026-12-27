package com.tomato.live.rider.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Extra information that only riders have.
 *
 * One row per rider. The primary key IS the user's id (users.id), so
 * "rider id" and "user id" are the same number everywhere:
 * /api/riders/{id}/location uses that id.
 *
 * capacity = how many orders this rider may carry at the same time.
 * Dispatch (later milestone) must never give a rider more than this.
 */
@Entity
@Table(name = "rider_profiles")
public class RiderProfile {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(nullable = false)
    private int capacity;

    protected RiderProfile() {
        // Required by JPA
    }

    public RiderProfile(Long userId, int capacity) {
        this.userId = userId;
        this.capacity = capacity;
    }

    public Long getUserId() { return userId; }
    public int getCapacity() { return capacity; }
}
