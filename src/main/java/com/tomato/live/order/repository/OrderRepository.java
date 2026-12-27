
package com.tomato.live.order.repository;

import com.tomato.live.dispatch.entity.OfferStatus;
import com.tomato.live.order.entity.Order;
import com.tomato.live.order.enums.OrderStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

	Optional<Order> findByIdAndCustomerId(Long id, Long customerId);

    /**
     * Loads an order AND locks its database row (SELECT ... FOR UPDATE).
     *
     * If two requests try to change the same order at the same moment, the
     * second one waits here until the first one has finished. When it continues,
     * it sees the NEW status, so the state-machine check stays correct.
     *
     * Must be called inside a @Transactional method - the lock lives as long
     * as the transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    Optional<Order> findByCustomerIdAndIdempotencyKey(
            Long customerId,
            String idempotencyKey
    );

    List<Order> findByCustomerId(Long customerId);

    /** How many orders of these statuses does this rider hold? (Used for capacity.) */
    long countByRiderIdAndStatusIn(Long riderId, Collection<OrderStatus> statuses);

    /** The orders a rider is currently responsible for (live tracking needs them). */
    List<Order> findByRiderIdAndStatusIn(Long riderId, Collection<OrderStatus> statuses);

    /**
     * Orders that are READY but still have no rider and nobody is being
     * asked about them right now. The dispatch worker retries these every
     * couple of seconds (e.g. when no rider was free the first time).
     */
    @Query("""
            select o.id from Order o
            where o.status = :status
              and o.riderId is null
              and not exists (select 1 from DispatchOffer d
                              where d.orderId = o.id and d.status = :pending)
            order by o.id
            """)
    List<Long> findIdsWaitingForRider(
            @Param("status") OrderStatus status,
            @Param("pending") OfferStatus pending);

}
