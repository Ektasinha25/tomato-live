package com.tomato.live.dispatch.service;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.common.transaction.AfterCommit;
import com.tomato.live.dispatch.dto.AcceptOfferResponse;
import com.tomato.live.dispatch.dto.OffersResponse;
import com.tomato.live.dispatch.entity.DispatchOffer;
import com.tomato.live.dispatch.entity.OfferStatus;
import com.tomato.live.dispatch.repository.DispatchOfferRepository;
import com.tomato.live.order.entity.Order;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.rider.entity.RiderProfile;
import com.tomato.live.rider.repository.RiderProfileRepository;
import com.tomato.live.tracking.service.TrackingService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Everything that CHANGES an offer lives here, and each method is ONE
 * database transaction that takes its locks in the same order every time:
 *
 *        offer row   ->   order row   ->   rider row
 *
 * (a method that doesn't need all three simply skips some, but never
 *  goes backwards). Always locking in the same order is what stops two
 *  transactions from waiting on each other forever (a "deadlock").
 *
 * The locks are the whole safety story:
 *   - order row  : only one transaction at a time may decide who gets an order
 *   - rider row  : only one transaction at a time may change a rider's load
 */
@Service
public class OfferService {

    /** What happened when dispatch tried to ask one rider about one order. */
    public enum Outcome {
        OFFERED,                 // the offer was created
        RIDER_BUSY,              // this rider has no free slot: try the next rider
        ORDER_NOT_AVAILABLE      // the order no longer needs a rider: stop
    }

    // A rider "carries" an order from the moment they accept it until it is delivered.
    private static final List<OrderStatus> CARRYING = OrderStatus.ASSIGNED_TO_RIDER;

    private final DispatchOfferRepository offerRepository;
    private final OrderRepository orderRepository;
    private final RiderProfileRepository riderProfileRepository;
    private final UserRepository userRepository;
    private final TrackingService trackingService;
    private final Clock clock;
    private final long offerSeconds;

    public OfferService(
            DispatchOfferRepository offerRepository,
            OrderRepository orderRepository,
            RiderProfileRepository riderProfileRepository,
            UserRepository userRepository,
            TrackingService trackingService,
            Clock clock,
            @Value("${app.dispatch.offer-seconds:30}") long offerSeconds) {

        this.offerRepository = offerRepository;
        this.orderRepository = orderRepository;
        this.riderProfileRepository = riderProfileRepository;
        this.userRepository = userRepository;
        this.trackingService = trackingService;
        this.clock = clock;
        this.offerSeconds = offerSeconds;
    }

    // ------------------------------------------------------------------
    // 1. DISPATCH side: ask one rider about one order
    // ------------------------------------------------------------------
    @Transactional
    public Outcome tryOffer(Long orderId, Long riderId) {

        // Lock the ORDER first. If another dispatch is deciding about this same
        // order right now, we wait here; when we continue we see its result.
        Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);

        boolean orderNeedsARider = order != null
                && order.getStatus() == OrderStatus.READY
                && order.getRiderId() == null
                && !offerRepository.existsByOrderIdAndStatus(orderId, OfferStatus.PENDING);

        if (!orderNeedsARider) {
            return Outcome.ORDER_NOT_AVAILABLE;
        }

        // Then lock the RIDER, so nobody else changes this rider's load while we count it.
        RiderProfile rider = riderProfileRepository.findByIdForUpdate(riderId).orElse(null);
        if (rider == null) {
            return Outcome.RIDER_BUSY;     // not a rider we know capacity for
        }

        // Load = orders already accepted + offers still waiting for an answer.
        // Counting open offers reserves a slot, so we don't offer a rider with
        // 1 free slot three orders at once.
        long load = orderRepository.countByRiderIdAndStatusIn(riderId, CARRYING)
                + offerRepository.countByRiderIdAndStatus(riderId, OfferStatus.PENDING);

        if (load >= rider.getCapacity()) {
            return Outcome.RIDER_BUSY;
        }

        Instant now = clock.instant();
        offerRepository.save(new DispatchOffer(orderId, riderId, now, now.plusSeconds(offerSeconds)));
        return Outcome.OFFERED;
    }

    // ------------------------------------------------------------------
    // 2. RIDER side: POST /api/riders/{id}/offers/{offerId}/accept
    // ------------------------------------------------------------------
    @Transactional
    public AcceptOfferResponse accept(Long riderId, Long offerId, String actorEmail) {

        checkItIsTheRiderThemselves(riderId, actorEmail);

        // Lock the OFFER first. If the same rider taps "accept" twice, or the
        // 30-second sweeper is expiring this very offer, we queue up here.
        // Another rider's offer is treated as "not found" (don't reveal it exists).
        DispatchOffer offer = offerRepository.findByIdForUpdate(offerId)
                .filter(o -> o.getRiderId().equals(riderId))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Offer not found"));

        // A repeated "accept" for an offer that already succeeded is fine: same answer.
        if (offer.getStatus() == OfferStatus.ACCEPTED) {
            return acceptedResponse(offer);
        }
        if (offer.getStatus() != OfferStatus.PENDING) {
            throw conflict("This offer is no longer open");
        }

        // THE TIMEOUT RULE. We compare the clock with expires_at ourselves, so a
        // late accept is refused even if the sweeper has not marked it EXPIRED yet.
        if (!clock.instant().isBefore(offer.getExpiresAt())) {
            throw conflict("This offer has expired (offers last " + offerSeconds + " seconds)");
        }

        // Lock the ORDER: only one rider can win it.
        Order order = orderRepository.findByIdForUpdate(offer.getOrderId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Order not found"));

        if (order.getStatus() != OrderStatus.READY || order.getRiderId() != null) {
            throw conflict("This order is no longer available");
        }

        // Lock the RIDER and make the final capacity check.
        RiderProfile rider = riderProfileRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "This rider has no rider profile"));

        long carrying = orderRepository.countByRiderIdAndStatusIn(riderId, CARRYING);
        if (carrying >= rider.getCapacity()) {
            throw conflict("You are already carrying the maximum of "
                    + rider.getCapacity() + " order(s)");
        }

        // All checks passed. Both changes are saved together when the method ends.
        order.assignRider(riderId);
        offer.markAccepted();

        // Tell the customer's live-tracking screen "a rider is on the way" (after the commit).
        Long acceptedOrderId = order.getId();
        AfterCommit.run(() -> trackingService.onOrderChanged(acceptedOrderId));

        return acceptedResponse(offer);
    }

    // ------------------------------------------------------------------
    // 3. WORKER side: an offer ran out of time
    // ------------------------------------------------------------------

    /**
     * Marks ONE overdue offer EXPIRED. Returns the order id so the caller can
     * offer that order to the next rider; returns empty if there was nothing
     * to do (the rider accepted in the meantime, or the time is not up yet).
     */
    @Transactional
    public Optional<Long> expireOffer(Long offerId) {

        DispatchOffer offer = offerRepository.findByIdForUpdate(offerId).orElse(null);

        if (offer == null
                || offer.getStatus() != OfferStatus.PENDING
                || clock.instant().isBefore(offer.getExpiresAt())) {
            return Optional.empty();
        }

        offer.markExpired();
        return Optional.of(offer.getOrderId());
    }

    // ------------------------------------------------------------------
    // 4. RIDER side: GET /api/riders/{id}/offers
    // ------------------------------------------------------------------
    @Transactional(readOnly = true)
    public OffersResponse listOpenOffers(Long riderId, String actorEmail) {

        checkItIsTheRiderThemselves(riderId, actorEmail);

        List<OffersResponse.OfferItem> items = offerRepository
                .findByRiderIdAndStatusAndExpiresAtAfter(riderId, OfferStatus.PENDING, clock.instant())
                .stream()
                .map(o -> new OffersResponse.OfferItem(o.getId(), o.getOrderId(), o.getExpiresAt()))
                .toList();

        return new OffersResponse(items);
    }

    // ------------------------------------------------------------------

    /**
     * The URL rule already says "RIDER only". This is the second half: the
     * id in the URL must be the logged-in rider's OWN id, so one rider can
     * neither read nor answer another rider's offers.
     */
    private void checkItIsTheRiderThemselves(Long riderId, String actorEmail) {

        User actor = userRepository.findByEmail(actorEmail)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "User not found"));

        if (!actor.getRoles().contains(Role.RIDER)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only riders have offers");
        }
        if (!actor.getId().equals(riderId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You can only use your own rider id");
        }
    }

    private AcceptOfferResponse acceptedResponse(DispatchOffer offer) {
        return new AcceptOfferResponse(
                offer.getId(), offer.getOrderId(), offer.getRiderId(), "ACCEPTED");
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
