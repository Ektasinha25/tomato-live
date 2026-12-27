package com.tomato.live.dispatch.repository;

import com.tomato.live.dispatch.entity.DispatchOffer;
import com.tomato.live.dispatch.entity.OfferStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DispatchOfferRepository extends JpaRepository<DispatchOffer, Long> {

    /** Loads an offer AND locks its row (SELECT ... FOR UPDATE). Use inside @Transactional. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from DispatchOffer o where o.id = :id")
    Optional<DispatchOffer> findByIdForUpdate(@Param("id") Long id);

    /** The offers a rider can still say yes to right now. */
    List<DispatchOffer> findByRiderIdAndStatusAndExpiresAtAfter(
            Long riderId, OfferStatus status, Instant now);

    /** Is somebody already being asked about this order? */
    boolean existsByOrderIdAndStatus(Long orderId, OfferStatus status);

    /** How many unanswered offers does this rider hold? (They reserve capacity.) */
    long countByRiderIdAndStatus(Long riderId, OfferStatus status);

    /** Ids of offers that are still PENDING although their time is up. */
    @Query("select o.id from DispatchOffer o where o.status = :status and o.expiresAt <= :now")
    List<Long> findIdsOverdue(@Param("status") OfferStatus status, @Param("now") Instant now);

    /** Every rider who was ever asked about this order (so we never ask twice). */
    @Query("select o.riderId from DispatchOffer o where o.orderId = :orderId")
    List<Long> findRiderIdsOfferedFor(@Param("orderId") Long orderId);
}
