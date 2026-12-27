package com.tomato.live.payment.service;

import com.tomato.live.order.entity.Order;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.payment.entity.PaymentEvent;
import com.tomato.live.payment.repository.PaymentEventRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;

/**
 * Applies ONE verified "payment succeeded" event to an order. The whole
 * method is one database transaction.
 *
 * Idempotent = sending the same event many times has the same effect as
 * sending it once. Two things make it so:
 *   1. the ORDER ROW is locked first, so two copies of an event (or two
 *      different events for one order) are handled strictly one after another;
 *   2. every processed event id is stored (payment_events), so the copy that
 *      arrives second finds it and does nothing.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    /** What happened to the event. */
    public enum Result {
        PROCESSED("processed"),
        DUPLICATE("duplicate"),
        ALREADY_PAID("already_paid"),
        ORDER_CANCELLED("order_cancelled");

        private final String text;

        Result(String text) {
            this.text = text;
        }

        public String text() {
            return text;
        }
    }

    private final OrderRepository orderRepository;
    private final PaymentEventRepository paymentEventRepository;
    private final Clock clock;

    public PaymentService(
            OrderRepository orderRepository,
            PaymentEventRepository paymentEventRepository,
            Clock clock) {

        this.orderRepository = orderRepository;
        this.paymentEventRepository = paymentEventRepository;
        this.clock = clock;
    }

    @Transactional
    public Result recordSuccessfulPayment(String eventId, Long orderId, BigDecimal amount) {

        // 1. Find the order AND lock its row: everything below happens one event at a time.
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Order not found"));

        // 2. Replay of an event we already processed? Do nothing (and say so).
        if (paymentEventRepository.existsById(eventId)) {
            return Result.DUPLICATE;
        }

        // 3. Did the customer pay enough? Less than the total does not count.
        //    (More than the total is accepted: the surplus would be refunded.)
        if (amount.compareTo(order.getTotal()) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Paid amount " + amount + " is less than the order total " + order.getTotal());
        }

        // 4. Remember this event id for ever, so a replay is recognised.
        Instant now = clock.instant();
        paymentEventRepository.save(new PaymentEvent(eventId, orderId, amount, now));

        // 5. A cancelled order cannot be accepted any more. The money would have to be
        //    refunded (not part of this mock), so we only record the event.
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return Result.ORDER_CANCELLED;
        }

        // 6. Paid once is paid: a second, different event for the same order changes nothing.
        if (order.isPaid()) {
            return Result.ALREADY_PAID;
        }

        // No save() needed: the order is managed by JPA and is written when the transaction commits.
        order.markPaid(amount, now);
        log.info("Order {} marked as paid (event {})", orderId, eventId);
        return Result.PROCESSED;
    }
}
