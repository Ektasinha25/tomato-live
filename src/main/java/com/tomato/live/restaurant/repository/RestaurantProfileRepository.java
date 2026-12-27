package com.tomato.live.restaurant.repository;

import com.tomato.live.restaurant.entity.RestaurantProfile;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RestaurantProfileRepository extends JpaRepository<RestaurantProfile, Long> {
    // findById(restaurantUserId) is inherited.
}
