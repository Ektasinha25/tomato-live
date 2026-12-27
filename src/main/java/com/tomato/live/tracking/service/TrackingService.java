package com.tomato.live.tracking.service;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.common.geo.GeoPoint;
import com.tomato.live.order.entity.Order;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.restaurant.service.PickupPointService;
import com.tomato.live.rider.store.RiderLocationStore;
import com.tomato.live.tracking.dto.TrackingEvent;
import com.tomato.live.tracking.service.EtaCalculator.Eta;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Clock;

/**
 * The rules of live tracking:
 *   - WHO may watch an order,
 *   - WHAT each message contains (status, rider position, ETA),
 *   - WHEN a message is sent.
 * The open connections themselves are managed by TrackingHub.
 *
 * Three kinds of events (the SSE "event name"):
 *   snapshot  the first message of every new connection: where things stand right now
 *   location  the rider moved (sent for every rider ping while the order is on its way)
 *   status    the order changed (rider assigned, picked up, delivered ...)
 *
 * Not @Transactional on purpose: a connection that stays open for many minutes
 * must never hold a database transaction open.
 */
@Service
public class TrackingService {

    private static final Logger log = LoggerFactory.getLogger(TrackingService.class);

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final RiderLocationStore riderLocationStore;
    private final PickupPointService pickupPointService;
    private final EtaCalculator etaCalculator;
    private final TrackingHub hub;
    private final Clock clock;

    public TrackingService(
            OrderRepository orderRepository,
            UserRepository userRepository,
            RiderLocationStore riderLocationStore,
            PickupPointService pickupPointService,
            EtaCalculator etaCalculator,
            TrackingHub hub,
            Clock clock) {

        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.riderLocationStore = riderLocationStore;
        this.pickupPointService = pickupPointService;
        this.etaCalculator = etaCalculator;
        this.hub = hub;
        this.clock = clock;
    }

    // ------------------------------------------------------------------
    // 1. A customer opens GET /api/orders/{id}/track
    // ------------------------------------------------------------------
    public SseEmitter subscribe(Long orderId, String actorEmail) {

        User actor = userRepository.findByEmail(actorEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        // Someone else's order looks exactly like an order that does not exist.
        Order order = orderRepository.findById(orderId)
                .filter(o -> mayWatch(actor, o))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        // Register FIRST, then read the current state: nothing that happens in
        // between can be missed.
        SseEmitter emitter = hub.register(orderId);

        TrackingEvent snapshot = buildEvent(order, latestRiderPosition(order));
        hub.sendNow(emitter, "snapshot", snapshot);

        // Already delivered or cancelled: nothing more will ever happen.
        if (isFinished(order)) {
            hub.complete(orderId, emitter);
        }
        return emitter;
    }

    // ------------------------------------------------------------------
    // 2. The rider sent a new position (called from RiderLocationService)
    // ------------------------------------------------------------------
    public void onRiderMoved(long riderId, double lat, double lng) {

        try {
            // Almost always nobody is watching: then a ping costs nothing extra.
            if (!hub.hasAnyWatchers()) {
                return;
            }

            GeoPoint here = new GeoPoint(lat, lng);

            for (Order order : orderRepository.findByRiderIdAndStatusIn(riderId, OrderStatus.ASSIGNED_TO_RIDER)) {
                if (hub.hasWatchers(order.getId())) {
                    hub.publish(order.getId(), "location", buildEvent(order, here));
                }
            }
        } catch (RuntimeException e) {
            // A tracking problem must never make a rider's ping fail.
            log.warn("Could not push the rider's location to watchers: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------
    // 3. The order changed (called AFTER the database commit)
    // ------------------------------------------------------------------
    public void onOrderChanged(Long orderId) {

        try {
            if (!hub.hasWatchers(orderId)) {
                return;
            }

            // Read the committed state fresh from the database.
            Order order = orderRepository.findById(orderId).orElse(null);
            if (order == null) {
                return;
            }

            TrackingEvent event = buildEvent(order, latestRiderPosition(order));

            if (isFinished(order)) {
                hub.publishLast(orderId, "status", event);    // send it, then close the stream
            } else {
                hub.publish(orderId, "status", event);
            }
        } catch (RuntimeException e) {
            log.warn("Could not push the status change of order {} to watchers: {}", orderId, e.toString());
        }
    }

    // ------------------------------------------------------------------

    /** The customer who placed the order, or an admin. */
    private boolean mayWatch(User actor, Order order) {
        return actor.getRoles().contains(Role.ADMIN)
                || (actor.getRoles().contains(Role.CUSTOMER) && actor.getId().equals(order.getCustomerId()));
    }

    private boolean isFinished(Order order) {
        return order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.CANCELLED;
    }

    /** Where is the rider right now? Null if there is no rider yet or they have gone offline. */
    private GeoPoint latestRiderPosition(Order order) {
        if (order.getRiderId() == null) {
            return null;
        }
        return riderLocationStore.find(order.getRiderId())
                .map(location -> new GeoPoint(location.lat(), location.lng()))
                .orElse(null);
    }

    /** One message = the order's status + the rider's position + the ETA. */
    TrackingEvent buildEvent(Order order, GeoPoint riderPosition) {

        GeoPoint pickup = (riderPosition != null && order.getStatus() == OrderStatus.READY)
                ? pickupPointService.pickupPointOf(order)
                : null;

        Eta eta = etaCalculator.calculate(
                order.getStatus(), riderPosition, pickup, pickupPointService.deliveryPointOf(order));

        return new TrackingEvent(
                order.getId(),
                order.getStatus(),
                order.getRiderId(),
                riderPosition != null ? riderPosition.lat() : null,
                riderPosition != null ? riderPosition.lng() : null,
                eta != null ? eta.seconds() : null,
                eta != null ? eta.distanceKm() : null,
                clock.instant());
    }
}
