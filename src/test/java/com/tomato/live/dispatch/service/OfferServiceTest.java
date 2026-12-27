package com.tomato.live.dispatch.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.dispatch.dto.AcceptOfferResponse;
import com.tomato.live.dispatch.entity.DispatchOffer;
import com.tomato.live.dispatch.entity.OfferStatus;
import com.tomato.live.dispatch.repository.DispatchOfferRepository;
import com.tomato.live.dispatch.service.OfferService.Outcome;
import com.tomato.live.order.entity.Order;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.rider.entity.RiderProfile;
import com.tomato.live.rider.repository.RiderProfileRepository;
import com.tomato.live.tracking.service.TrackingService;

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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

/**
 * Tests the rules in OfferService WITHOUT a database (fake repositories).
 * These check the RULES; the locking itself is proven in the live race test.
 *
 * Cast: rider 20 (capacity 2), another rider 21, order 500 (READY, restaurant 10).
 * The fake clock stands still at 12:00:00, so "30 seconds later" is exact.
 */
@ExtendWith(MockitoExtension.class)
class OfferServiceTest {

    @Mock DispatchOfferRepository offerRepository;
    @Mock OrderRepository orderRepository;
    @Mock RiderProfileRepository riderProfileRepository;
    @Mock UserRepository userRepository;
    @Mock TrackingService trackingService;

    private static final long ORDER_ID = 500L;
    private static final long RIDER_ID = 20L;
    private static final long OFFER_ID = 7L;

    private final Instant noon = Instant.parse("2026-12-27T12:00:00Z");
    private OfferService service;
    private Order order;

    private void clockAt(Instant instant) {
        service = new OfferService(offerRepository, orderRepository, riderProfileRepository,
                userRepository, trackingService, Clock.fixed(instant, ZoneOffset.UTC), 30);
    }

    @BeforeEach
    void setUp() {
        clockAt(noon);

        order = new Order(1L, 10L, new BigDecimal("18.52"), new BigDecimal("73.85"),
                new BigDecimal("250"), "key");
        ReflectionTestUtils.setField(order, "id", ORDER_ID);
        order.updateStatus(OrderStatus.READY);
        lenient().when(orderRepository.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));

        // rider 20 has room for 2 orders, currently carries 0 and holds 0 open offers
        lenient().when(riderProfileRepository.findByIdForUpdate(RIDER_ID))
                .thenReturn(Optional.of(new RiderProfile(RIDER_ID, 2)));
        lenient().when(orderRepository.countByRiderIdAndStatusIn(any(), any())).thenReturn(0L);
        lenient().when(offerRepository.countByRiderIdAndStatus(any(), any())).thenReturn(0L);
        lenient().when(offerRepository.existsByOrderIdAndStatus(ORDER_ID, OfferStatus.PENDING)).thenReturn(false);
    }

    // ---------- helpers ----------

    private void loggedInAs(long id, String email, Role role) {
        User u = mock(User.class);
        lenient().when(u.getId()).thenReturn(id);
        lenient().when(u.getRoles()).thenReturn(Set.of(role));
        lenient().when(userRepository.findByEmail(email)).thenReturn(Optional.of(u));
    }

    /** An offer for rider 20 on order 500 that was made at noon (so it dies at 12:00:30). */
    private DispatchOffer pendingOffer() {
        DispatchOffer offer = new DispatchOffer(ORDER_ID, RIDER_ID, noon, noon.plusSeconds(30));
        ReflectionTestUtils.setField(offer, "id", OFFER_ID);
        lenient().when(offerRepository.findByIdForUpdate(OFFER_ID)).thenReturn(Optional.of(offer));
        return offer;
    }

    private int statusOf(Runnable action) {
        return assertThrows(ResponseStatusException.class, action::run).getStatusCode().value();
    }

    // ================= tryOffer (dispatch asks a rider) =================

    @Test
    void offersTheOrderToARiderWithRoom() {
        assertEquals(Outcome.OFFERED, service.tryOffer(ORDER_ID, RIDER_ID));

        // the offer must last exactly 30 seconds
        verify(offerRepository).save(org.mockito.ArgumentMatchers.argThat(o ->
                o.getOrderId().equals(ORDER_ID)
                && o.getRiderId().equals(RIDER_ID)
                && o.getStatus() == OfferStatus.PENDING
                && o.getExpiresAt().equals(noon.plusSeconds(30))));
    }

    @Test
    void doesNotOfferAnOrderThatAlreadyHasAnOpenOffer() {
        when(offerRepository.existsByOrderIdAndStatus(ORDER_ID, OfferStatus.PENDING)).thenReturn(true);

        assertEquals(Outcome.ORDER_NOT_AVAILABLE, service.tryOffer(ORDER_ID, RIDER_ID));
        verify(offerRepository, never()).save(any());
    }

    @Test
    void doesNotOfferAnOrderThatAlreadyHasARider() {
        order.assignRider(99L);

        assertEquals(Outcome.ORDER_NOT_AVAILABLE, service.tryOffer(ORDER_ID, RIDER_ID));
    }

    @Test
    void doesNotOfferAnOrderThatIsNotReady() {
        order.updateStatus(OrderStatus.PICKED_UP);

        assertEquals(Outcome.ORDER_NOT_AVAILABLE, service.tryOffer(ORDER_ID, RIDER_ID));
    }

    @Test
    void aRiderWhoIsFullIsSkipped() {
        // capacity 2 = 1 order already accepted + 1 offer still open
        when(orderRepository.countByRiderIdAndStatusIn(any(), any())).thenReturn(1L);
        when(offerRepository.countByRiderIdAndStatus(RIDER_ID, OfferStatus.PENDING)).thenReturn(1L);

        assertEquals(Outcome.RIDER_BUSY, service.tryOffer(ORDER_ID, RIDER_ID));
        verify(offerRepository, never()).save(any());
    }

    @Test
    void aRiderWithOneFreeSlotStillGetsAnOffer() {
        when(orderRepository.countByRiderIdAndStatusIn(any(), any())).thenReturn(1L);   // 1 of 2 used

        assertEquals(Outcome.OFFERED, service.tryOffer(ORDER_ID, RIDER_ID));
    }

    // ================= accept =================

    @Test
    void riderCanAcceptAnOpenOffer() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        DispatchOffer offer = pendingOffer();

        AcceptOfferResponse r = service.accept(RIDER_ID, OFFER_ID, "rider@x.com");

        assertEquals("ACCEPTED", r.status());
        assertEquals(ORDER_ID, r.orderId());
        assertEquals(RIDER_ID, order.getRiderId());                 // the order is theirs now
        assertEquals(OfferStatus.ACCEPTED, offer.getStatus());
    }

    @Test
    void acceptingTellsTheCustomersLiveScreen() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        pendingOffer();

        service.accept(RIDER_ID, OFFER_ID, "rider@x.com");

        verify(trackingService).onOrderChanged(ORDER_ID);
    }

    @Test
    void aRefusedAcceptTellsNobody() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        pendingOffer();
        clockAt(noon.plusSeconds(31));

        assertEquals(409, statusOf(() -> service.accept(RIDER_ID, OFFER_ID, "rider@x.com")));

        verify(trackingService, never()).onOrderChanged(any());
    }

    @Test
    void acceptingAfterTheThirtySecondsIsRefused() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        pendingOffer();
        clockAt(noon.plusSeconds(31));                                // the rider was too slow

        assertEquals(409, statusOf(() -> service.accept(RIDER_ID, OFFER_ID, "rider@x.com")));
        assertEquals(null, order.getRiderId());                       // nothing was assigned
    }

    @Test
    void acceptingExactlyAtThirtySecondsIsAlreadyTooLate() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        pendingOffer();
        clockAt(noon.plusSeconds(30));

        assertEquals(409, statusOf(() -> service.accept(RIDER_ID, OFFER_ID, "rider@x.com")));
    }

    @Test
    void acceptingJustInsideThirtySecondsWorks() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        pendingOffer();
        clockAt(noon.plusSeconds(29));

        assertEquals("ACCEPTED", service.accept(RIDER_ID, OFFER_ID, "rider@x.com").status());
    }

    @Test
    void anOffer_thatWasMarkedExpiredCannotBeAccepted() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        pendingOffer().markExpired();

        assertEquals(409, statusOf(() -> service.accept(RIDER_ID, OFFER_ID, "rider@x.com")));
    }

    @Test
    void acceptingTwiceGivesTheSameAnswer() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        pendingOffer();

        AcceptOfferResponse first = service.accept(RIDER_ID, OFFER_ID, "rider@x.com");
        AcceptOfferResponse second = service.accept(RIDER_ID, OFFER_ID, "rider@x.com");

        assertEquals(first, second);
    }

    @Test
    void cannotAcceptIfTheOrderGotARiderMeanwhile() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        pendingOffer();
        order.assignRider(99L);                                       // somebody else won

        assertEquals(409, statusOf(() -> service.accept(RIDER_ID, OFFER_ID, "rider@x.com")));
        assertEquals(99L, order.getRiderId());                        // and the winner stays the winner
    }

    @Test
    void cannotAcceptIfTheRiderIsAlreadyAtCapacity() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        pendingOffer();
        when(orderRepository.countByRiderIdAndStatusIn(any(), any())).thenReturn(2L);   // capacity is 2

        assertEquals(409, statusOf(() -> service.accept(RIDER_ID, OFFER_ID, "rider@x.com")));
        assertEquals(null, order.getRiderId());
    }

    @Test
    void anotherRidersOfferLooksLikeItDoesNotExist() {
        loggedInAs(21, "rider21@x.com", Role.RIDER);
        pendingOffer();                                               // belongs to rider 20

        assertEquals(404, statusOf(() -> service.accept(21L, OFFER_ID, "rider21@x.com")));
    }

    @Test
    void aRiderCannotUseAnotherRidersId() {
        loggedInAs(21, "rider21@x.com", Role.RIDER);

        assertEquals(403, statusOf(() -> service.accept(RIDER_ID, OFFER_ID, "rider21@x.com")));
    }

    @Test
    void aNonRiderCannotAccept() {
        loggedInAs(RIDER_ID, "cust@x.com", Role.CUSTOMER);

        assertEquals(403, statusOf(() -> service.accept(RIDER_ID, OFFER_ID, "cust@x.com")));
    }

    @Test
    void unknownOfferIs404() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        when(offerRepository.findByIdForUpdate(999L)).thenReturn(Optional.empty());

        assertEquals(404, statusOf(() -> service.accept(RIDER_ID, 999L, "rider@x.com")));
    }

    // ================= expireOffer (the 30-second sweeper) =================

    @Test
    void anOverdueOfferIsExpiredAndTheOrderIdIsReturned() {
        DispatchOffer offer = pendingOffer();
        clockAt(noon.plusSeconds(31));

        Optional<Long> orderToRetry = service.expireOffer(OFFER_ID);

        assertEquals(Optional.of(ORDER_ID), orderToRetry);
        assertEquals(OfferStatus.EXPIRED, offer.getStatus());
    }

    @Test
    void anOfferThatIsNotOverdueYetIsLeftAlone() {
        DispatchOffer offer = pendingOffer();
        clockAt(noon.plusSeconds(10));

        assertTrue(service.expireOffer(OFFER_ID).isEmpty());
        assertEquals(OfferStatus.PENDING, offer.getStatus());
    }

    @Test
    void anOfferThatWasAcceptedInTheMeantimeIsNotExpired() {
        DispatchOffer offer = pendingOffer();
        offer.markAccepted();
        clockAt(noon.plusSeconds(31));

        assertTrue(service.expireOffer(OFFER_ID).isEmpty());
        assertEquals(OfferStatus.ACCEPTED, offer.getStatus());
    }

    // ================= listing =================

    @Test
    void ridersSeeTheirOpenOffers() {
        loggedInAs(RIDER_ID, "rider@x.com", Role.RIDER);
        DispatchOffer offer = pendingOffer();
        when(offerRepository.findByRiderIdAndStatusAndExpiresAtAfter(RIDER_ID, OfferStatus.PENDING, noon))
                .thenReturn(List.of(offer));

        var response = service.listOpenOffers(RIDER_ID, "rider@x.com");

        assertEquals(1, response.offers().size());
        assertEquals(OFFER_ID, response.offers().get(0).offerId());
        assertEquals(ORDER_ID, response.offers().get(0).orderId());
    }

    @Test
    void aRiderCannotListAnotherRidersOffers() {
        loggedInAs(21, "rider21@x.com", Role.RIDER);

        assertEquals(403, statusOf(() -> service.listOpenOffers(RIDER_ID, "rider21@x.com")));
    }
}
