
package com.tomato.live.order.service;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.order.dto.CreateOrderRequest;
import com.tomato.live.order.dto.OrderResponse;
import com.tomato.live.order.entity.Order;
import com.tomato.live.order.repository.OrderRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;

    public OrderService(
            OrderRepository orderRepository,
            UserRepository userRepository) {

        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public OrderResponse createOrder(
            String customerEmail,
            String idempotencyKey,
            CreateOrderRequest request) {

        // 1. Validate the idempotency key
        if (idempotencyKey == null
                || idempotencyKey.isBlank()
                || idempotencyKey.length() > 100) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A valid Idempotency-Key header is required"
            );
        }

        // 2. Find the logged-in customer
        User customer = userRepository.findByEmail(customerEmail)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Customer not found"
                ));

        // 3. Ensure the user has the CUSTOMER role
        if (!customer.getRoles().contains(Role.CUSTOMER)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only customers can create orders"
            );
        }

        // 4. Check whether this request was already processed
        var existingOrder = orderRepository
                .findByCustomerIdAndIdempotencyKey(
                        customer.getId(),
                        idempotencyKey
                );

        if (existingOrder.isPresent()) {
            return mapToResponse(existingOrder.get());
        }

        // 5. Find the restaurant account
        User restaurant = userRepository.findById(request.restaurantId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Restaurant not found"
                ));

        // 6. Verify that this account has the RESTAURANT role
        if (!restaurant.getRoles().contains(Role.RESTAURANT)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Selected user is not a restaurant"
            );
        }

        // 7. Create the order
        Order order = new Order(
                customer.getId(),
                restaurant.getId(),
                request.deliveryLatitude(),
                request.deliveryLongitude(),
                request.total(),
                idempotencyKey
        );

        // 8. Save the order in PostgreSQL
        Order savedOrder = orderRepository.save(order);

        // 9. Return the response
        return mapToResponse(savedOrder);
    }

    private OrderResponse mapToResponse(Order order) {

        return new OrderResponse(
                order.getId(),
                order.getRestaurantId(),
                order.getTotal(),
                order.getStatus(),
                order.getCreatedAt()
        );
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrderById(
            Long orderId,
            String customerEmail) {

        // 1. Find the logged-in customer
        User customer = userRepository.findByEmail(customerEmail)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Customer not found"
                ));

        // 2. Find the order belonging to this customer
        Order order = orderRepository
                .findByIdAndCustomerId(orderId, customer.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Order not found"
                ));

        return mapToResponse(order);
    }
}
