
package com.tomato.live.order.repository;

import com.tomato.live.order.entity.Order;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.List;

public interface OrderRepository extends JpaRepository<Order, Long> {
	
	Optional<Order> findByIdAndCustomerId(Long id, Long customerId);

    Optional<Order> findByCustomerIdAndIdempotencyKey(
            Long customerId,
            String idempotencyKey
    );

    List<Order> findByCustomerId(Long customerId);

}
