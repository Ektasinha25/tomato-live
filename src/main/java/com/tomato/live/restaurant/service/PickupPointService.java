package com.tomato.live.restaurant.service;

import com.tomato.live.common.geo.GeoPoint;
import com.tomato.live.order.entity.Order;
import com.tomato.live.restaurant.repository.RestaurantProfileRepository;

import org.springframework.stereotype.Service;

/**
 * Where does the rider collect this order? At the restaurant.
 * If we do not know where the restaurant is, the delivery address is the best
 * guess we have, so dispatch and tracking still work.
 *
 * Used by dispatch (find riders near the pickup) and tracking (ETA).
 */
@Service
public class PickupPointService {

    private final RestaurantProfileRepository restaurantProfileRepository;

    public PickupPointService(RestaurantProfileRepository restaurantProfileRepository) {
        this.restaurantProfileRepository = restaurantProfileRepository;
    }

    public GeoPoint pickupPointOf(Order order) {
        return restaurantProfileRepository.findById(order.getRestaurantId())
                .map(r -> new GeoPoint(r.getLatitude(), r.getLongitude()))
                .orElseGet(() -> deliveryPointOf(order));
    }

    public GeoPoint deliveryPointOf(Order order) {
        return new GeoPoint(
                order.getDeliveryLatitude().doubleValue(),
                order.getDeliveryLongitude().doubleValue());
    }
}
