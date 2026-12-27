
package com.tomato.live.order.service;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.common.transaction.AfterCommit;
import com.tomato.live.dispatch.queue.DispatchQueue;
import com.tomato.live.order.dto.CreateOrderRequest;
import com.tomato.live.order.dto.OrderResponse;
import com.tomato.live.order.entity.Order;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.payment.service.PaymentPolicy;
import com.tomato.live.tracking.service.TrackingService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final DispatchQueue dispatchQueue;
    private final TrackingService trackingService;
    private final PaymentPolicy paymentPolicy;

    public OrderService(
            OrderRepository orderRepository,
            UserRepository userRepository,
            DispatchQueue dispatchQueue,
            TrackingService trackingService,
            PaymentPolicy paymentPolicy) {

        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.dispatchQueue = dispatchQueue;
        this.trackingService = trackingService;
        this.paymentPolicy = paymentPolicy;
    }

    // NOTE: there is deliberately NO @Transactional here.
    // Each repository call runs in its own small transaction. That lets us
    // catch a duplicate-key error from save() and then safely read the
    // existing order (see step 8). Inside one big transaction, PostgreSQL
    // would refuse any further query after the failed insert.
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

        // 8. Save the order in PostgreSQL.
        //    If two identical requests arrive at the same instant, both can
        //    pass the check in step 4. The database's UNIQUE constraint
        //    (customer_id + idempotency_key) lets only one insert win.
        //    The loser lands in the catch block and gets the winner's order.
        try {
            Order savedOrder = orderRepository.save(order);

            // 9. Return the response
            return mapToResponse(savedOrder);

        } catch (DataIntegrityViolationException e) {
            return orderRepository
                    .findByCustomerIdAndIdempotencyKey(
                            customer.getId(),
                            idempotencyKey
                    )
                    .map(this::mapToResponse)
                    .orElseThrow(() -> e);   // a different problem: rethrow it
        }
    }

    // ------------------------------------------------------------------
    // CHANGE ORDER STATUS  (POST /api/orders/{id}/status)
    // ------------------------------------------------------------------
    @Transactional
    public OrderResponse updateStatus(
            Long orderId,
            String actorEmail,
            OrderStatus newStatus) {

        // 1. Who is calling?
        User actor = userRepository.findByEmail(actorEmail)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "User not found"
                ));

        // 2. Load the order AND lock its row, so two simultaneous updates
        //    cannot both read the same old status.
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Order not found"
                ));

        // 3. Is THIS person allowed to make THIS change?  (403 if not)
        checkActorMayChangeStatus(actor, order, newStatus);

        // 4. Is this change valid in the order lifecycle?  (409 if not)
        OrderStatus currentStatus = order.getStatus();

        if (!currentStatus.canTransitionTo(newStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot change order status from "
                            + currentStatus + " to " + newStatus
            );
        }

        // 4b. Payment rule (M6): an order can only be ACCEPTED after the payment provider
        //     has confirmed the payment (the signed webhook sets paid_at). This applies to
        //     everybody, admin included, so nobody can skip the payment.  (409 if unpaid)
        if (newStatus == OrderStatus.ACCEPTED
                && paymentPolicy.mustBePaidBeforeAccept()
                && !order.isPaid()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Order has not been paid yet - it can only be accepted after payment succeeds"
            );
        }

        // 5. Apply the change. No save() needed: the order is "managed" by
        //    JPA inside this transaction, so the change is written to the
        //    database automatically when the method finishes (dirty checking).
        order.updateStatus(newStatus);

        // 6. The food is ready: ask the dispatch worker to find a rider.
        //    We only drop the order id on a queue; the slow work (finding and
        //    asking riders) happens later in the background, never in this request.
        //    Why AFTER the commit? If we queued it first, the worker could pick it up
        //    before the READY status is saved and wrongly see an order that is "not ready yet".
        if (newStatus == OrderStatus.READY) {
            AfterCommit.run(() -> enqueueQuietly(orderId));
        }

        // 7. Tell anybody watching this order live (the customer's tracking stream).
        AfterCommit.run(() -> trackingService.onOrderChanged(orderId));

        return mapToResponse(order);
    }

    /**
     * If the queue (Redis) is down we only log it: the status change itself
     * must not fail, and the dispatch worker's safety net finds READY orders anyway.
     */
    private void enqueueQuietly(Long orderId) {
        try {
            dispatchQueue.enqueue(orderId);
        } catch (RuntimeException e) {
            log.warn("Could not queue order {} for dispatch (the worker will find it): {}",
                    orderId, e.toString());
        }
    }

    /**
     * The "WHO" rules. (The lifecycle rules - "WHAT order" - live in the
     * OrderStatus enum.)
     *
     *   ACCEPTED, READY  -> the restaurant that owns this order
     *   CANCELLED        -> the customer who placed it, or the owning restaurant
     *   PICKED_UP,       -> only the rider who accepted this order (set by dispatch)
     *   DELIVERED
     *   ADMIN            -> may make any change that is valid in the lifecycle
     */
    private void checkActorMayChangeStatus(
            User actor,
            Order order,
            OrderStatus newStatus) {

        if (actor.getRoles().contains(Role.ADMIN)) {
            return;
        }

        boolean isOwningRestaurant =
                actor.getRoles().contains(Role.RESTAURANT)
                && actor.getId().equals(order.getRestaurantId());

        boolean isOrderCustomer =
                actor.getRoles().contains(Role.CUSTOMER)
                && actor.getId().equals(order.getCustomerId());

        boolean isAssignedRider =
                actor.getRoles().contains(Role.RIDER)
                && actor.getId().equals(order.getRiderId());   // false while riderId is null

        boolean allowed = switch (newStatus) {
            case ACCEPTED, READY   -> isOwningRestaurant;
            case CANCELLED         -> isOrderCustomer || isOwningRestaurant;
            case PICKED_UP, DELIVERED -> isAssignedRider;
            case PLACED            -> false;      // an order can never go back
        };

        if (!allowed) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You are not allowed to change this order to " + newStatus
            );
        }
    }

    private OrderResponse mapToResponse(Order order) {

        return new OrderResponse(
                order.getId(),
                order.getRestaurantId(),
                order.getTotal(),
                order.getStatus(),
                order.getCreatedAt(),
                order.getRiderId(),
                order.isPaid()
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
