
package com.tomato.live.order.repository;

import com.tomato.live.order.entity.Order;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.List;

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

}
