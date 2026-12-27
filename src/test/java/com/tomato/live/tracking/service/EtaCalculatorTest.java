package com.tomato.live.tracking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tomato.live.common.geo.GeoPoint;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.tracking.service.EtaCalculator.Eta;

import org.junit.jupiter.api.Test;

/**
 * Speed is 36 km/h in these tests, which is exactly 10 m/s, so the numbers are easy to check:
 * 0.01 degrees of latitude is about 1.112 km, which is about 111 seconds.
 */
class EtaCalculatorTest {

    private final EtaCalculator calculator = new EtaCalculator(36);

    private final GeoPoint rider = new GeoPoint(18.50, 73.85);
    private final GeoPoint restaurant = new GeoPoint(18.51, 73.85);     // 1.1 km north of the rider
    private final GeoPoint customer = new GeoPoint(18.52, 73.85);       // another 1.1 km north

    @Test
    void whenPickedUpOnlyTheWayToTheCustomerCounts() {
        Eta eta = calculator.calculate(OrderStatus.PICKED_UP, rider, restaurant, customer);

        assertEquals(2.22, eta.distanceKm(), 0.02);         // rider -> customer
        assertEquals(222, eta.seconds(), 3);
    }

    @Test
    void beforePickupTheRiderMustVisitTheRestaurantFirst() {
        // The rider is just BEYOND the customer's street: going straight to the customer would be
        // only 1.1 km, but the food is still at the restaurant, 2.2 km back, so the trip is
        // rider -> restaurant (2.22 km) + restaurant -> customer (1.11 km).
        GeoPoint riderBeyondCustomer = new GeoPoint(18.53, 73.85);

        Eta eta = calculator.calculate(OrderStatus.READY, riderBeyondCustomer, restaurant, customer);

        assertEquals(3.34, eta.distanceKm(), 0.04);
        assertEquals(334, eta.seconds(), 4);
    }

    @Test
    void theEtaShrinksAsTheRiderGetsCloser() {
        Eta far = calculator.calculate(OrderStatus.PICKED_UP, new GeoPoint(18.45, 73.85), restaurant, customer);
        Eta near = calculator.calculate(OrderStatus.PICKED_UP, new GeoPoint(18.51, 73.85), restaurant, customer);

        assertTrue(near.seconds() < far.seconds());
    }

    @Test
    void aRiderStandingAtTheCustomerHasAnEtaOfAboutZero() {
        Eta eta = calculator.calculate(OrderStatus.PICKED_UP, customer, restaurant, customer);

        assertEquals(0, eta.seconds());
    }

    @Test
    void aDeliveredOrderIsZero() {
        Eta eta = calculator.calculate(OrderStatus.DELIVERED, null, null, customer);

        assertEquals(0, eta.seconds());
        assertEquals(0.0, eta.distanceKm());
    }

    @Test
    void noRiderPositionMeansNoEta() {
        assertNull(calculator.calculate(OrderStatus.PICKED_UP, null, restaurant, customer));
    }

    @Test
    void ordersWithoutARiderYetHaveNoEta() {
        assertNull(calculator.calculate(OrderStatus.PLACED, rider, restaurant, customer));
        assertNull(calculator.calculate(OrderStatus.ACCEPTED, rider, restaurant, customer));
        assertNull(calculator.calculate(OrderStatus.CANCELLED, rider, restaurant, customer));
    }

    @Test
    void aSlowerSpeedGivesALongerEta() {
        Eta fast = new EtaCalculator(40).calculate(OrderStatus.PICKED_UP, rider, restaurant, customer);
        Eta slow = new EtaCalculator(10).calculate(OrderStatus.PICKED_UP, rider, restaurant, customer);

        assertEquals(4, slow.seconds() / (double) fast.seconds(), 0.05);
    }
}
