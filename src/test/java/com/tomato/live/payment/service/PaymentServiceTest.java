package com.tomato.live.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomato.live.order.entity.Order;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.payment.entity.PaymentEvent;
import com.tomato.live.payment.repository.PaymentEventRepository;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

/** Tests what a verified "payment succeeded" event does to an order (fake repositories). */
@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock OrderRepository orderRepository;
    @Mock PaymentEventRepository paymentEventRepository;

    private static final Instant NOW = Instant.parse("2026-12-27T10:00:00Z");
    private static final long ORDER_ID = 42L;

    private PaymentService service;

    @BeforeEach
    void setUp() {
        service = new PaymentService(orderRepository, paymentEventRepository,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /** An order with total 250.00, found by the locking query. */
    private Order order(OrderStatus status) {
        Order o = new Order(1L, 10L, new BigDecimal("18.52"), new BigDecimal("73.85"),
                new BigDecimal("250.00"), "k");
        ReflectionTestUtils.setField(o, "id", ORDER_ID);
        o.updateStatus(status);
        when(orderRepository.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(o));
        return o;
    }

    @Test
    void successfulPaymentMarksTheOrderPaid() {
        Order o = order(OrderStatus.PLACED);
        when(paymentEventRepository.existsById("evt_1")).thenReturn(false);

        PaymentService.Result r = service.recordSuccessfulPayment("evt_1", ORDER_ID, new BigDecimal("250.00"));

        assertEquals(PaymentService.Result.PROCESSED, r);
        assertTrue(o.isPaid());
        assertEquals(NOW, o.getPaidAt());
        assertEquals(new BigDecimal("250.00"), o.getPaidAmount());
        verify(paymentEventRepository).save(any(PaymentEvent.class));
    }

    @Test
    void sameEventIdTwiceIsADuplicateAndChangesNothing() {
        Order o = order(OrderStatus.PLACED);
        when(paymentEventRepository.existsById("evt_1")).thenReturn(true);

        PaymentService.Result r = service.recordSuccessfulPayment("evt_1", ORDER_ID, new BigDecimal("250.00"));

        assertEquals(PaymentService.Result.DUPLICATE, r);
        assertFalse(o.isPaid());
        verify(paymentEventRepository, never()).save(any());
    }

    @Test
    void secondDifferentEventForAPaidOrderIsAlreadyPaid() {
        Order o = order(OrderStatus.PLACED);
        o.markPaid(new BigDecimal("250.00"), NOW.minusSeconds(60));
        when(paymentEventRepository.existsById("evt_2")).thenReturn(false);

        PaymentService.Result r = service.recordSuccessfulPayment("evt_2", ORDER_ID, new BigDecimal("250.00"));

        assertEquals(PaymentService.Result.ALREADY_PAID, r);
        assertEquals(NOW.minusSeconds(60), o.getPaidAt());   // the first payment time is kept
        verify(paymentEventRepository).save(any(PaymentEvent.class));   // the event is still remembered
    }

    @Test
    void unknownOrderIs404() {
        when(orderRepository.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.empty());

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () ->
                service.recordSuccessfulPayment("evt_1", ORDER_ID, new BigDecimal("250.00")));

        assertEquals(404, e.getStatusCode().value());
    }

    @Test
    void paymentBelowTheTotalIsRefusedAndNotRemembered() {
        Order o = order(OrderStatus.PLACED);
        when(paymentEventRepository.existsById("evt_1")).thenReturn(false);

        ResponseStatusException e = assertThrows(ResponseStatusException.class, () ->
                service.recordSuccessfulPayment("evt_1", ORDER_ID, new BigDecimal("249.99")));

        assertEquals(400, e.getStatusCode().value());
        assertFalse(o.isPaid());
        verify(paymentEventRepository, never()).save(any());
    }

    @Test
    void payingMoreThanTheTotalIsAccepted() {
        Order o = order(OrderStatus.PLACED);
        when(paymentEventRepository.existsById("evt_1")).thenReturn(false);

        PaymentService.Result r = service.recordSuccessfulPayment("evt_1", ORDER_ID, new BigDecimal("300.00"));

        assertEquals(PaymentService.Result.PROCESSED, r);
        assertTrue(o.isPaid());
    }

    @Test
    void cancelledOrderIsNotMarkedPaid() {
        Order o = order(OrderStatus.CANCELLED);
        when(paymentEventRepository.existsById("evt_1")).thenReturn(false);

        PaymentService.Result r = service.recordSuccessfulPayment("evt_1", ORDER_ID, new BigDecimal("250.00"));

        assertEquals(PaymentService.Result.ORDER_CANCELLED, r);
        assertFalse(o.isPaid());
        verify(paymentEventRepository).save(any(PaymentEvent.class));
    }
}
