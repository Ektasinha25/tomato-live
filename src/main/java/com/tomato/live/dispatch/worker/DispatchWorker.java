package com.tomato.live.dispatch.worker;

import com.tomato.live.dispatch.entity.OfferStatus;
import com.tomato.live.dispatch.queue.DispatchQueue;
import com.tomato.live.dispatch.repository.DispatchOfferRepository;
import com.tomato.live.dispatch.service.DispatchService;
import com.tomato.live.dispatch.service.OfferService;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.OrderRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Optional;

/**
 * The background worker. It runs on its own timer thread, NEVER inside an
 * HTTP request. Two jobs:
 *
 *   FAST LANE  (every 0.5 s): take order ids from the queue and dispatch them.
 *   SAFETY NET (every 2 s)  : (a) expire offers whose 30 seconds are over and
 *                             offer those orders to the next rider;
 *                             (b) retry READY orders that still have no rider
 *                                 (nobody was free the first time, or the
 *                                 queue message was lost in a crash).
 *
 * The database is the source of truth: "READY and no rider and no open offer"
 * means "this order needs dispatch", whether or not the queue still remembers it.
 */
@Component
public class DispatchWorker {

    private static final Logger log = LoggerFactory.getLogger(DispatchWorker.class);

    // Never spend more than this many orders on one tick, so one tick cannot run forever.
    private static final int MAX_PER_TICK = 200;

    private final DispatchQueue queue;
    private final DispatchService dispatchService;
    private final OfferService offerService;
    private final DispatchOfferRepository offerRepository;
    private final OrderRepository orderRepository;
    private final Clock clock;

    public DispatchWorker(
            DispatchQueue queue,
            DispatchService dispatchService,
            OfferService offerService,
            DispatchOfferRepository offerRepository,
            OrderRepository orderRepository,
            Clock clock) {

        this.queue = queue;
        this.dispatchService = dispatchService;
        this.offerService = offerService;
        this.offerRepository = offerRepository;
        this.orderRepository = orderRepository;
        this.clock = clock;
    }

    // ---------------- FAST LANE ----------------
    @Scheduled(fixedDelay = 500)
    public void drainQueue() {
        try {
            for (int i = 0; i < MAX_PER_TICK; i++) {
                Optional<Long> next = queue.poll();
                if (next.isEmpty()) {
                    return;                      // queue is empty
                }
                dispatchSafely(next.get());
            }
        } catch (RuntimeException e) {
            // e.g. Redis is down. Log it and try again on the next tick.
            log.warn("Dispatch queue could not be read: {}", e.toString());
        }
    }

    // ---------------- SAFETY NET ----------------
    @Scheduled(fixedDelay = 2000)
    public void housekeeping() {
        try {
            expireOverdueOffers();
            retryWaitingOrders();
        } catch (RuntimeException e) {
            log.warn("Dispatch housekeeping failed: {}", e.toString());
        }
    }

    /** (a) Offers nobody answered in time: close them and move to the next rider. */
    private void expireOverdueOffers() {
        var overdueIds = offerRepository.findIdsOverdue(OfferStatus.PENDING, clock.instant());

        for (Long offerId : overdueIds) {
            offerService.expireOffer(offerId).ifPresent(orderId -> {
                log.info("Offer {} for order {} expired - trying the next rider", offerId, orderId);
                dispatchSafely(orderId);
            });
        }
    }

    /** (b) READY orders that still need a rider. */
    private void retryWaitingOrders() {
        var waiting = orderRepository.findIdsWaitingForRider(OrderStatus.READY, OfferStatus.PENDING);

        for (Long orderId : waiting) {
            dispatchSafely(orderId);
        }
    }

    // One bad order must never stop the others.
    private void dispatchSafely(Long orderId) {
        try {
            dispatchService.dispatch(orderId);
        } catch (RuntimeException e) {
            log.warn("Dispatch of order {} failed: {}", orderId, e.toString());
        }
    }
}
