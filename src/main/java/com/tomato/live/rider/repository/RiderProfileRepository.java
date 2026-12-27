package com.tomato.live.rider.repository;

import com.tomato.live.rider.entity.RiderProfile;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RiderProfileRepository extends JpaRepository<RiderProfile, Long> {
    // findById(userId) is inherited - the primary key is the user's id.
}
