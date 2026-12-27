package com.tomato.live.tracking.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.common.geo.GeoPoint;
import com.tomato.live.order.entity.Order;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.restaurant.service.PickupPointService;
import com.tomato.live.rider.store.RiderLocation;
import com.tomato.live.rider.store.RiderLocationStore;
import com.tomato.live.tracking.dto.TrackingEvent;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Tests WHO may watch, WHAT each event contains and WHEN it is sent.
 * The real connections (TrackingHub) are faked, so we can look at what would be sent.
 *
 * Cast: customer 1 owns order 500 (restaurant 10 at 18.51/73.85, delivery at 18.52/73.85).
 *       rider 31 carries it. The fake rider speed is 36 km/h (= 10 m/s).
 */
@ExtendWith(MockitoExtension.class)
class TrackingServiceTest {

    @Mock OrderRepository orderRepository;
    @Mock UserRepository userRepository;
    @Mock RiderLocationStore riderLocationStore;
    @Mock PickupPointService pickupPointService;
    @Mock TrackingHub hub;

    private static final long ORDER_ID = 500L;
    private static final long RIDER_ID = 31L;
    private static final GeoPoint RESTAURANT = new GeoPoint(18.51, 73.85);
    private static final GeoPoint CUSTOMER_HOME = new GeoPoint(18.52, 73.85);

    private TrackingService service;
    private Order order;
    private final SseEmitter emitter = new SseEmitter(1000L);

    @BeforeEach
    void setUp() {
        service = new TrackingService(orderRepository, userRepository, riderLocationStore,
                pickupPointService, new EtaCalculator(36), hub,
                Clock.fixed(Instant.parse("2026-12-27T10:00:00Z"), ZoneOffset.UTC));

        order = new Order(1L, 10L, new BigDecimal("18.52"), new BigDecimal("73.85"),
                new BigDecimal("250"), "key");
        ReflectionTestUtils.setField(order, "id", ORDER_ID);
        lenient().when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));
        lenient().when(pickupPointService.pickupPointOf(order)).thenReturn(RESTAURANT);
        lenient().when(pickupPointService.deliveryPointOf(order)).thenReturn(CUSTOMER_HOME);
        lenient().when(hub.register(ORDER_ID)).thenReturn(emitter);
    }

    private void loggedInAs(long id, String email, Role role) {
        User u = mock(User.class);
        lenient().when(u.getId()).thenReturn(id);
        lenient().when(u.getRoles()).thenReturn(Set.of(role));
        lenient().when(userRepository.findByEmail(email)).thenReturn(Optional.of(u));
    }

    private void riderIsAt(double lat, double lng) {
        when(riderLocationStore.find(RIDER_ID)).thenReturn(Optional.of(
                new RiderLocation(RIDER_ID, lat, lng, Instant.parse("2026-12-27T10:00:00Z"), true)));
    }

    private TrackingEvent sentAs(String eventName) {
        ArgumentCaptor<TrackingEvent> captor = ArgumentCaptor.forClass(TrackingEvent.class);
        verify(hub).publish(eq(ORDER_ID), eq(eventName), captor.capture());
        return captor.getValue();
    }

    private int statusOf(Runnable action) {
        return assertThrows(ResponseStatusException.class, action::run).getStatusCode().value();
    }

    // ================= subscribe: WHO may watch =================

    @Test
    void theCustomerWhoPlacedTheOrderMayWatch() {
        loggedInAs(1, "cust@x.com", Role.CUSTOMER);

        assertEquals(emitter, service.subscribe(ORDER_ID, "cust@x.com"));
    }

    @Test
    void anAdminMayWatchAnyOrder() {
        loggedInAs(99, "admin@x.com", Role.ADMIN);

        assertEquals(emitter, service.subscribe(ORDER_ID, "admin@x.com"));
    }

    @Test
    void anotherCustomerGetsA404NotA403() {
        loggedInAs(2, "other@x.com", Role.CUSTOMER);

        assertEquals(404, statusOf(() -> service.subscribe(ORDER_ID, "other@x.com")));
        verify(hub, never()).register(anyLong());
    }

    @Test
    void aRestaurantOrRiderMayNotWatch() {
        loggedInAs(10, "rest@x.com", Role.RESTAURANT);
        loggedInAs(31, "rider@x.com", Role.RIDER);

        assertEquals(404, statusOf(() -> service.subscribe(ORDER_ID, "rest@x.com")));
        assertEquals(404, statusOf(() -> service.subscribe(ORDER_ID, "rider@x.com")));
    }

    @Test
    void anUnknownOrderIs404() {
        loggedInAs(1, "cust@x.com", Role.CUSTOMER);
        when(orderRepository.findById(999L)).thenReturn(Optional.empty());

        assertEquals(404, statusOf(() -> service.subscribe(999L, "cust@x.com")));
    }

    // ================= subscribe: the first message =================

    @Test
    void theFirstMessageIsASnapshotOfTheCurrentState() {
        loggedInAs(1, "cust@x.com", Role.CUSTOMER);
        order.updateStatus(OrderStatus.ACCEPTED);                 // no rider yet

        service.subscribe(ORDER_ID, "cust@x.com");

        ArgumentCaptor<TrackingEvent> sent = ArgumentCaptor.forClass(TrackingEvent.class);
        verify(hub).sendNow(eq(emitter), eq("snapshot"), sent.capture());
        assertEquals(OrderStatus.ACCEPTED, sent.getValue().status());
        assertNull(sent.getValue().riderId());
        assertNull(sent.getValue().lat());                       // nobody to show yet
        assertNull(sent.getValue().etaSeconds());                // and no ETA
        assertEquals(ORDER_ID, sent.getValue().orderId());
    }

    @Test
    void aLateWatcherImmediatelySeesTheRidersLastPositionAndEta() {
        loggedInAs(1, "cust@x.com", Role.CUSTOMER);
        order.updateStatus(OrderStatus.PICKED_UP);
        order.assignRider(RIDER_ID);
        riderIsAt(18.51, 73.85);                                  // 1.1 km from the customer

        service.subscribe(ORDER_ID, "cust@x.com");

        ArgumentCaptor<TrackingEvent> sent = ArgumentCaptor.forClass(TrackingEvent.class);
        verify(hub).sendNow(eq(emitter), eq("snapshot"), sent.capture());
        assertEquals(RIDER_ID, sent.getValue().riderId());
        assertEquals(18.51, sent.getValue().lat());
        assertEquals(111, sent.getValue().etaSeconds(), 3);       // 1.11 km at 10 m/s
    }

    @Test
    void anAlreadyFinishedOrderGetsTheSnapshotAndTheStreamIsClosed() {
        loggedInAs(1, "cust@x.com", Role.CUSTOMER);
        order.updateStatus(OrderStatus.DELIVERED);

        service.subscribe(ORDER_ID, "cust@x.com");

        verify(hub).sendNow(eq(emitter), eq("snapshot"), any());
        verify(hub).complete(ORDER_ID, emitter);
    }

    @Test
    void anOrderInProgressKeepsTheStreamOpen() {
        loggedInAs(1, "cust@x.com", Role.CUSTOMER);
        order.updateStatus(OrderStatus.READY);

        service.subscribe(ORDER_ID, "cust@x.com");

        verify(hub, never()).complete(anyLong(), any());
    }

    // ================= rider moved =================

    @Test
    void aRiderPingBecomesALocationEventWithAnEta() {
        order.updateStatus(OrderStatus.PICKED_UP);
        order.assignRider(RIDER_ID);
        when(hub.hasAnyWatchers()).thenReturn(true);
        when(hub.hasWatchers(ORDER_ID)).thenReturn(true);
        when(orderRepository.findByRiderIdAndStatusIn(RIDER_ID, OrderStatus.ASSIGNED_TO_RIDER))
                .thenReturn(List.of(order));

        service.onRiderMoved(RIDER_ID, 18.50, 73.85);             // 2.2 km from the customer

        TrackingEvent e = sentAs("location");
        assertEquals(RIDER_ID, e.riderId());
        assertEquals(18.50, e.lat());
        assertEquals(73.85, e.lng());
        assertEquals(222, e.etaSeconds(), 4);
        assertEquals(2.22, e.distanceKm(), 0.03);
        assertNotNull(e.timestamp());
    }

    @Test
    void theEtaShrinksWhileTheRiderApproaches() {
        order.updateStatus(OrderStatus.PICKED_UP);
        order.assignRider(RIDER_ID);
        when(hub.hasAnyWatchers()).thenReturn(true);
        when(hub.hasWatchers(ORDER_ID)).thenReturn(true);
        when(orderRepository.findByRiderIdAndStatusIn(RIDER_ID, OrderStatus.ASSIGNED_TO_RIDER))
                .thenReturn(List.of(order));

        service.onRiderMoved(RIDER_ID, 18.50, 73.85);
        service.onRiderMoved(RIDER_ID, 18.515, 73.85);

        ArgumentCaptor<TrackingEvent> all = ArgumentCaptor.forClass(TrackingEvent.class);
        verify(hub, org.mockito.Mockito.times(2)).publish(eq(ORDER_ID), eq("location"), all.capture());
        assertEquals(true, all.getAllValues().get(1).etaSeconds() < all.getAllValues().get(0).etaSeconds());
    }

    @Test
    void aPingCostsNothingWhenNobodyIsWatching() {
        when(hub.hasAnyWatchers()).thenReturn(false);

        service.onRiderMoved(RIDER_ID, 18.50, 73.85);

        verify(orderRepository, never()).findByRiderIdAndStatusIn(anyLong(), any());
    }

    @Test
    void ordersNobodyWatchesAreSkipped() {
        order.updateStatus(OrderStatus.PICKED_UP);
        when(hub.hasAnyWatchers()).thenReturn(true);
        when(hub.hasWatchers(ORDER_ID)).thenReturn(false);
        when(orderRepository.findByRiderIdAndStatusIn(RIDER_ID, OrderStatus.ASSIGNED_TO_RIDER))
                .thenReturn(List.of(order));

        service.onRiderMoved(RIDER_ID, 18.50, 73.85);

        verify(hub, never()).publish(anyLong(), any(), any());
    }

    @Test
    void aTrackingProblemNeverBreaksTheRidersPing() {
        when(hub.hasAnyWatchers()).thenThrow(new RuntimeException("boom"));

        service.onRiderMoved(RIDER_ID, 18.50, 73.85);             // must not throw
    }

    // ================= order changed =================

    @Test
    void aStatusChangeIsPushedAsAStatusEvent() {
        order.updateStatus(OrderStatus.PICKED_UP);
        order.assignRider(RIDER_ID);
        when(hub.hasWatchers(ORDER_ID)).thenReturn(true);
        riderIsAt(18.51, 73.85);

        service.onOrderChanged(ORDER_ID);

        TrackingEvent e = sentAs("status");
        assertEquals(OrderStatus.PICKED_UP, e.status());
        assertEquals(RIDER_ID, e.riderId());
        verify(hub, never()).publishLast(anyLong(), any(), any());
    }

    @Test
    void whenTheRiderIsAssignedTheEventShowsWhoIsComing() {
        order.updateStatus(OrderStatus.READY);
        order.assignRider(RIDER_ID);
        when(hub.hasWatchers(ORDER_ID)).thenReturn(true);
        riderIsAt(18.50, 73.85);

        service.onOrderChanged(ORDER_ID);

        TrackingEvent e = sentAs("status");
        assertEquals(OrderStatus.READY, e.status());
        assertEquals(RIDER_ID, e.riderId());
        assertEquals(222, e.etaSeconds(), 4);                     // rider -> restaurant -> customer
    }

    @Test
    void deliveryIsTheLastMessageAndEndsTheStream() {
        order.updateStatus(OrderStatus.DELIVERED);
        order.assignRider(RIDER_ID);
        when(hub.hasWatchers(ORDER_ID)).thenReturn(true);
        when(riderLocationStore.find(RIDER_ID)).thenReturn(Optional.empty());

        service.onOrderChanged(ORDER_ID);

        ArgumentCaptor<TrackingEvent> sent = ArgumentCaptor.forClass(TrackingEvent.class);
        verify(hub).publishLast(eq(ORDER_ID), eq("status"), sent.capture());
        assertEquals(OrderStatus.DELIVERED, sent.getValue().status());
        assertEquals(0L, sent.getValue().etaSeconds());
    }

    @Test
    void cancellationAlsoEndsTheStream() {
        order.updateStatus(OrderStatus.CANCELLED);
        when(hub.hasWatchers(ORDER_ID)).thenReturn(true);

        service.onOrderChanged(ORDER_ID);

        verify(hub).publishLast(eq(ORDER_ID), eq("status"), any());
    }

    @Test
    void nothingHappensWhenNobodyWatchesTheOrder() {
        when(hub.hasWatchers(ORDER_ID)).thenReturn(false);

        service.onOrderChanged(ORDER_ID);

        verify(orderRepository, never()).findById(anyLong());
        verify(hub, never()).publish(anyLong(), any(), any());
    }
}
