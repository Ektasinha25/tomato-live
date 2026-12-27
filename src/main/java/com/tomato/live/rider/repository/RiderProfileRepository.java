package com.tomato.live.rider.repository;

import com.tomato.live.rider.entity.RiderProfile;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface RiderProfileRepository extends JpaRepository<RiderProfile, Long> {
    // findById(userId) is inherited - the primary key is the user's id.

    /**
     * Loads the rider's profile AND locks its row (SELECT ... FOR UPDATE).
     *
     * This is the "one at a time, please" gate for a rider's capacity: while
     * one transaction counts the rider's orders and gives them one more, every
     * other transaction that wants the same rider waits here. Use inside @Transactional.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RiderProfile r where r.userId = :id")
    Optional<RiderProfile> findByIdForUpdate(@Param("id") Long id);
}
