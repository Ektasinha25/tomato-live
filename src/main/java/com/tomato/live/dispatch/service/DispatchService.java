package com.tomato.live.dispatch.service;

import com.tomato.live.dispatch.repository.DispatchOfferRepository;
import com.tomato.live.dispatch.service.OfferService.Outcome;
import com.tomato.live.order.entity.Order;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.restaurant.entity.RestaurantProfile;
import com.tomato.live.restaurant.repository.RestaurantProfileRepository;
import com.tomato.live.rider.store.NearbyRider;
import com.tomato.live.rider.store.RiderLocationStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Decides WHO to ask about a READY order: the nearest online rider who
 * still has room and has not been asked about this order yet.
 *
 * This class only CHOOSES. The actual "create the offer" step is
 * OfferService.tryOffer, which does it under database locks.
 *
 * There is deliberately no @Transactional here: each tryOffer call is its
 * own short transaction. That way we never hold a lock on one rider while
 * trying the next one (holding several locks at once is how deadlocks start).
 */
@Service
public class DispatchService {

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);

    // How many riders we look at per attempt. The nearest 30 online riders is plenty.
    private static final int MAX_CANDIDATES = 30;

    private final OrderRepository orderRepository;
    private final RestaurantProfileRepository restaurantProfileRepository;
    private final DispatchOfferRepository offerRepository;
    private final RiderLocationStore riderLocationStore;
    private final OfferService offerService;
    private final double radiusKm;

    public DispatchService(
            OrderRepository orderRepository,
            RestaurantProfileRepository restaurantProfileRepository,
            DispatchOfferRepository offerRepository,
            RiderLocationStore riderLocationStore,
            OfferService offerService,
            @Value("${app.dispatch.radius-km:10}") double radiusKm) {

        this.orderRepository = orderRepository;
        this.restaurantProfileRepository = restaurantProfileRepository;
        this.offerRepository = offerRepository;
        this.riderLocationStore = riderLocationStore;
        this.offerService = offerService;
        this.radiusKm = radiusKm;
    }

    /**
     * Tries to hand the order to one rider.
     * Returns true if an offer was made; false if the order was not eligible
     * or nobody suitable was available (the worker will simply try again later).
     */
    public boolean dispatch(Long orderId) {

        // Quick check without a lock. (The real decision is made again, under a lock, in tryOffer.)
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null
                || order.getStatus() != OrderStatus.READY
                || order.getRiderId() != null) {
            return false;
        }

        double[] pickup = pickupPointOf(order);   // {lat, lng}

        // Riders who were already asked about this order and let it expire: skip them.
        Set<Long> alreadyAsked = new HashSet<>(offerRepository.findRiderIdsOfferedFor(orderId));

        // Online riders inside the radius, nearest first (this is the Redis GEO query from M3).
        List<NearbyRider> candidates =
                riderLocationStore.findNearbyOnline(pickup[0], pickup[1], radiusKm, MAX_CANDIDATES);

        for (NearbyRider candidate : candidates) {

            if (alreadyAsked.contains(candidate.riderId())) {
                continue;
            }

            Outcome outcome = offerService.tryOffer(orderId, candidate.riderId());

            switch (outcome) {
                case OFFERED -> {
                    log.info("Order {} offered to rider {} ({} km away)",
                            orderId, candidate.riderId(), candidate.distanceKm());
                    return true;
                }
                case ORDER_NOT_AVAILABLE -> {
                    return false;           // someone else already handled it
                }
                case RIDER_BUSY -> { /* try the next nearest rider */ }
            }
        }

        log.debug("Order {}: no rider available right now", orderId);
        return false;
    }

    /**
     * Where should the rider go? To the restaurant. If we do not know where
     * the restaurant is, the delivery address is the best guess we have.
     */
    private double[] pickupPointOf(Order order) {
        return restaurantProfileRepository.findById(order.getRestaurantId())
                .map(r -> new double[] { r.getLatitude(), r.getLongitude() })
                .orElseGet(() -> new double[] {
                        order.getDeliveryLatitude().doubleValue(),
                        order.getDeliveryLongitude().doubleValue() });
    }
}
