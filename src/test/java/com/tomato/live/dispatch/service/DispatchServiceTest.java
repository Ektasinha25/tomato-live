package com.tomato.live.dispatch.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomato.live.dispatch.repository.DispatchOfferRepository;
import com.tomato.live.dispatch.service.OfferService.Outcome;
import com.tomato.live.order.entity.Order;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.restaurant.entity.RestaurantProfile;
import com.tomato.live.restaurant.repository.RestaurantProfileRepository;
import com.tomato.live.restaurant.service.PickupPointService;
import com.tomato.live.rider.store.NearbyRider;
import com.tomato.live.rider.store.RiderLocationStore;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Tests WHO dispatch picks, without a database or Redis.
 * Order 500 is READY and belongs to restaurant 10, which stands at (18.5, 73.8).
 */
@ExtendWith(MockitoExtension.class)
class DispatchServiceTest {

    @Mock OrderRepository orderRepository;
    @Mock RestaurantProfileRepository restaurantProfileRepository;
    @Mock DispatchOfferRepository offerRepository;
    @Mock RiderLocationStore riderLocationStore;
    @Mock OfferService offerService;

    private static final long ORDER_ID = 500L;
    private DispatchService service;
    private Order order;

    @BeforeEach
    void setUp() {
        // the real PickupPointService on top of the fake repository
        service = new DispatchService(orderRepository, new PickupPointService(restaurantProfileRepository),
                offerRepository, riderLocationStore, offerService, 10.0);

        order = new Order(1L, 10L, new BigDecimal("19.0"), new BigDecimal("74.0"),
                new BigDecimal("250"), "key");
        ReflectionTestUtils.setField(order, "id", ORDER_ID);
        order.updateStatus(OrderStatus.READY);
        lenient().when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));
        lenient().when(restaurantProfileRepository.findById(10L))
                .thenReturn(Optional.of(new RestaurantProfile(10L, 18.5, 73.8)));
        lenient().when(offerRepository.findRiderIdsOfferedFor(ORDER_ID)).thenReturn(List.of());
    }

    private void ridersNearby(NearbyRider... riders) {
        when(riderLocationStore.findNearbyOnline(eq(18.5), eq(73.8), eq(10.0), anyInt()))
                .thenReturn(List.of(riders));
    }

    @Test
    void asksTheNearestRiderFirst() {
        ridersNearby(new NearbyRider(31, 0.4), new NearbyRider(32, 1.2), new NearbyRider(33, 3.0));
        when(offerService.tryOffer(ORDER_ID, 31L)).thenReturn(Outcome.OFFERED);

        assertTrue(service.dispatch(ORDER_ID));

        verify(offerService).tryOffer(ORDER_ID, 31L);
        verify(offerService, never()).tryOffer(ORDER_ID, 32L);      // stops after the first success
    }

    @Test
    void searchesAroundTheRestaurantNotTheDeliveryAddress() {
        ridersNearby(new NearbyRider(31, 0.4));
        when(offerService.tryOffer(ORDER_ID, 31L)).thenReturn(Outcome.OFFERED);

        service.dispatch(ORDER_ID);

        verify(riderLocationStore).findNearbyOnline(eq(18.5), eq(73.8), eq(10.0), anyInt());
    }

    @Test
    void ifTheRestaurantHasNoLocationTheDeliveryAddressIsUsed() {
        when(restaurantProfileRepository.findById(10L)).thenReturn(Optional.empty());
        when(riderLocationStore.findNearbyOnline(eq(19.0), eq(74.0), eq(10.0), anyInt()))
                .thenReturn(List.of(new NearbyRider(31, 0.4)));
        when(offerService.tryOffer(ORDER_ID, 31L)).thenReturn(Outcome.OFFERED);

        assertTrue(service.dispatch(ORDER_ID));
    }

    @Test
    void skipsABusyRiderAndAsksTheNextNearest() {
        ridersNearby(new NearbyRider(31, 0.4), new NearbyRider(32, 1.2));
        when(offerService.tryOffer(ORDER_ID, 31L)).thenReturn(Outcome.RIDER_BUSY);
        when(offerService.tryOffer(ORDER_ID, 32L)).thenReturn(Outcome.OFFERED);

        assertTrue(service.dispatch(ORDER_ID));

        var order = inOrder(offerService);
        order.verify(offerService).tryOffer(ORDER_ID, 31L);
        order.verify(offerService).tryOffer(ORDER_ID, 32L);
    }

    @Test
    void neverAsksARiderWhoAlreadyLetThisOrderExpire() {
        when(offerRepository.findRiderIdsOfferedFor(ORDER_ID)).thenReturn(List.of(31L));
        ridersNearby(new NearbyRider(31, 0.4), new NearbyRider(32, 1.2));
        when(offerService.tryOffer(ORDER_ID, 32L)).thenReturn(Outcome.OFFERED);

        assertTrue(service.dispatch(ORDER_ID));

        verify(offerService, never()).tryOffer(ORDER_ID, 31L);      // "moves to the next rider"
    }

    @Test
    void returnsFalseWhenNobodyIsNearby() {
        ridersNearby();

        assertFalse(service.dispatch(ORDER_ID));
        verify(offerService, never()).tryOffer(anyLong(), anyLong());
    }

    @Test
    void returnsFalseWhenEveryRiderIsBusy() {
        ridersNearby(new NearbyRider(31, 0.4), new NearbyRider(32, 1.2));
        when(offerService.tryOffer(eq(ORDER_ID), anyLong())).thenReturn(Outcome.RIDER_BUSY);

        assertFalse(service.dispatch(ORDER_ID));
    }

    @Test
    void stopsAtOnceIfTheOrderWasHandledByAnotherDispatch() {
        ridersNearby(new NearbyRider(31, 0.4), new NearbyRider(32, 1.2));
        when(offerService.tryOffer(ORDER_ID, 31L)).thenReturn(Outcome.ORDER_NOT_AVAILABLE);

        assertFalse(service.dispatch(ORDER_ID));

        verify(offerService, never()).tryOffer(ORDER_ID, 32L);
    }

    @Test
    void ignoresOrdersThatAreNotReady() {
        order.updateStatus(OrderStatus.PICKED_UP);

        assertFalse(service.dispatch(ORDER_ID));
        verify(riderLocationStore, never()).findNearbyOnline(anyDouble(), anyDouble(), anyDouble(), anyInt());
    }

    @Test
    void ignoresOrdersThatAlreadyHaveARider() {
        order.assignRider(31L);

        assertFalse(service.dispatch(ORDER_ID));
        verify(riderLocationStore, never()).findNearbyOnline(anyDouble(), anyDouble(), anyDouble(), anyInt());
    }

    @Test
    void ignoresUnknownOrders() {
        when(orderRepository.findById(999L)).thenReturn(Optional.empty());

        assertFalse(service.dispatch(999L));
    }

    private static long anyLong() {
        return org.mockito.ArgumentMatchers.anyLong();
    }
}
