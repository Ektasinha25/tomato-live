package com.tomato.live.restaurant.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import com.tomato.live.common.geo.GeoPoint;
import com.tomato.live.order.entity.Order;
import com.tomato.live.restaurant.entity.RestaurantProfile;
import com.tomato.live.restaurant.repository.RestaurantProfileRepository;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PickupPointServiceTest {

    @Mock RestaurantProfileRepository restaurantProfileRepository;
    @InjectMocks PickupPointService service;

    private Order order() {
        return new Order(1L, 10L, new BigDecimal("19.0"), new BigDecimal("74.0"),
                new BigDecimal("250"), "key");
    }

    @Test
    void theRestaurantsOwnPositionIsUsedWhenKnown() {
        when(restaurantProfileRepository.findById(10L))
                .thenReturn(Optional.of(new RestaurantProfile(10L, 18.5, 73.8)));

        assertEquals(new GeoPoint(18.5, 73.8), service.pickupPointOf(order()));
    }

    @Test
    void theDeliveryAddressIsTheFallback() {
        when(restaurantProfileRepository.findById(10L)).thenReturn(Optional.empty());

        assertEquals(new GeoPoint(19.0, 74.0), service.pickupPointOf(order()));
    }

    @Test
    void theDeliveryPointIsTheCustomersAddress() {
        assertEquals(new GeoPoint(19.0, 74.0), service.deliveryPointOf(order()));
    }
}
