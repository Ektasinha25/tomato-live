package com.tomato.live.order.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.dispatch.queue.DispatchQueue;
import com.tomato.live.order.dto.CreateOrderRequest;
import com.tomato.live.order.dto.OrderResponse;
import com.tomato.live.order.entity.Order;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.payment.service.PaymentPolicy;
import com.tomato.live.tracking.service.TrackingService;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

/**
 * Tests the business rules of OrderService WITHOUT a database.
 * The repositories are fakes ("mocks") that return whatever we tell them to.
 *
 * Cast of characters used in every test:
 *   customer   id 1   (CUSTOMER)  - owns the order
 *   restaurant id 10  (RESTAURANT)- owns the order
 *   other      id 11  (RESTAURANT)- a DIFFERENT restaurant
 *   rider      id 20  (RIDER)
 *   admin      id 99  (ADMIN)
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock OrderRepository orderRepository;
    @Mock UserRepository userRepository;
    @Mock DispatchQueue dispatchQueue;
    @Mock TrackingService trackingService;
    @Mock PaymentPolicy paymentPolicy;   // returns false unless a test says otherwise
    @InjectMocks OrderService orderService;

    private static final long ORDER_ID = 500L;

    // ---------- small helpers to keep the tests short ----------

    private User user(long id, String email, Role role) {
        User u = mock(User.class);
        lenient().when(u.getId()).thenReturn(id);
        lenient().when(u.getRoles()).thenReturn(Set.of(role));
        lenient().when(userRepository.findByEmail(email)).thenReturn(Optional.of(u));
        return u;
    }

    /** An order of customer 1 at restaurant 10, already moved to `status`. */
    private Order orderInStatus(OrderStatus status) {
        Order order = new Order(1L, 10L,
                new BigDecimal("18.52"), new BigDecimal("73.85"),
                new BigDecimal("250.00"), "key-1");
        ReflectionTestUtils.setField(order, "id", ORDER_ID);   // the database would have given it an id
        if (status != OrderStatus.PLACED) {
            order.updateStatus(status);   // test shortcut: jump straight to it
        }
        lenient().when(orderRepository.findByIdForUpdate(ORDER_ID))
                .thenReturn(Optional.of(order));
        return order;
    }

    private int statusOf(Runnable action) {
        ResponseStatusException e =
                assertThrows(ResponseStatusException.class, action::run);
        return e.getStatusCode().value();
    }

    // ================= STATUS CHANGES: the happy paths =================

    @Test
    void restaurantCanAcceptItsOwnOrder() {
        user(10, "rest@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.PLACED);

        OrderResponse r = orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.ACCEPTED);

        assertEquals(OrderStatus.ACCEPTED, r.status());
    }

    @Test
    void restaurantCanMarkAcceptedOrderReady() {
        user(10, "rest@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.ACCEPTED);

        OrderResponse r = orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.READY);

        assertEquals(OrderStatus.READY, r.status());
    }

    @Test
    void customerCanCancelPlacedOrder() {
        user(1, "cust@x.com", Role.CUSTOMER);
        orderInStatus(OrderStatus.PLACED);

        OrderResponse r = orderService.updateStatus(ORDER_ID, "cust@x.com", OrderStatus.CANCELLED);

        assertEquals(OrderStatus.CANCELLED, r.status());
    }

    @Test
    void customerCanCancelAcceptedOrder() {
        user(1, "cust@x.com", Role.CUSTOMER);
        orderInStatus(OrderStatus.ACCEPTED);

        OrderResponse r = orderService.updateStatus(ORDER_ID, "cust@x.com", OrderStatus.CANCELLED);

        assertEquals(OrderStatus.CANCELLED, r.status());
    }

    @Test
    void restaurantCanRejectPlacedOrder() {
        user(10, "rest@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.PLACED);

        OrderResponse r = orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.CANCELLED);

        assertEquals(OrderStatus.CANCELLED, r.status());
    }

    @Test
    void adminCanMakeAnyValidChange() {
        user(99, "admin@x.com", Role.ADMIN);
        orderInStatus(OrderStatus.READY);

        OrderResponse r = orderService.updateStatus(ORDER_ID, "admin@x.com", OrderStatus.PICKED_UP);

        assertEquals(OrderStatus.PICKED_UP, r.status());
    }

    // ============ STATUS CHANGES: WHO is not allowed -> 403 ============

    @Test
    void anotherRestaurantCannotAccept() {
        user(11, "other@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.PLACED);

        assertEquals(403, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "other@x.com", OrderStatus.ACCEPTED)));
    }

    @Test
    void customerCannotAcceptTheirOwnOrder() {
        user(1, "cust@x.com", Role.CUSTOMER);
        orderInStatus(OrderStatus.PLACED);

        assertEquals(403, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "cust@x.com", OrderStatus.ACCEPTED)));
    }

    @Test
    void anotherCustomerCannotCancel() {
        user(2, "stranger@x.com", Role.CUSTOMER);
        orderInStatus(OrderStatus.PLACED);

        assertEquals(403, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "stranger@x.com", OrderStatus.CANCELLED)));
    }

    @Test
    void riderWhoDidNotAcceptTheOrderCannotPickItUp() {
        user(20, "rider@x.com", Role.RIDER);
        orderInStatus(OrderStatus.READY);          // nobody has accepted it yet

        assertEquals(403, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "rider@x.com", OrderStatus.PICKED_UP)));
    }

    @Test
    void aDifferentRiderCannotPickItUp() {
        user(21, "other-rider@x.com", Role.RIDER);
        orderInStatus(OrderStatus.READY).assignRider(20L);   // rider 20 owns it

        assertEquals(403, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "other-rider@x.com", OrderStatus.PICKED_UP)));
    }

    // ======== DISPATCH: the rider who accepted drives the order ========

    @Test
    void theAssignedRiderCanPickUpAndDeliver() {
        user(20, "rider@x.com", Role.RIDER);
        Order order = orderInStatus(OrderStatus.READY);
        order.assignRider(20L);

        OrderResponse picked = orderService.updateStatus(ORDER_ID, "rider@x.com", OrderStatus.PICKED_UP);
        assertEquals(OrderStatus.PICKED_UP, picked.status());
        assertEquals(20L, picked.riderId());

        OrderResponse delivered = orderService.updateStatus(ORDER_ID, "rider@x.com", OrderStatus.DELIVERED);
        assertEquals(OrderStatus.DELIVERED, delivered.status());
    }

    @Test
    void markingAnOrderReadyPutsItOnTheDispatchQueue() {
        user(10, "rest@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.ACCEPTED);

        orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.READY);

        verify(dispatchQueue).enqueue(ORDER_ID);
    }

    @Test
    void everyStatusChangeIsPushedToPeopleWatchingTheOrderLive() {
        user(10, "rest@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.PLACED);

        orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.ACCEPTED);

        verify(trackingService).onOrderChanged(ORDER_ID);
    }

    @Test
    void aRefusedStatusChangeIsNotPushedToWatchers() {
        user(11, "other@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.PLACED);

        assertEquals(403, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "other@x.com", OrderStatus.ACCEPTED)));

        verify(trackingService, never()).onOrderChanged(anyLong());
    }

    @Test
    void otherStatusChangesDoNotTouchTheQueue() {
        user(10, "rest@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.PLACED);

        orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.ACCEPTED);

        verify(dispatchQueue, never()).enqueue(anyLong());
    }

    @Test
    void ifTheQueueIsDownTheStatusChangeStillSucceeds() {
        user(10, "rest@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.ACCEPTED);
        doThrow(new RuntimeException("redis down")).when(dispatchQueue).enqueue(anyLong());

        OrderResponse r = orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.READY);

        assertEquals(OrderStatus.READY, r.status());   // the worker's safety net will find it
    }

    // ======== STATUS CHANGES: lifecycle violations -> 409 ========

    @Test
    void cannotSkipAStep() {
        user(10, "rest@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.PLACED);          // PLACED -> READY skips ACCEPTED

        assertEquals(409, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.READY)));
    }

    @Test
    void cannotGoBackwards() {
        user(99, "admin@x.com", Role.ADMIN);
        orderInStatus(OrderStatus.READY);           // READY -> ACCEPTED goes back

        assertEquals(409, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "admin@x.com", OrderStatus.ACCEPTED)));
    }

    @Test
    void cannotCancelOnceFoodIsReady() {
        user(1, "cust@x.com", Role.CUSTOMER);
        orderInStatus(OrderStatus.READY);

        assertEquals(409, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "cust@x.com", OrderStatus.CANCELLED)));
    }

    @Test
    void cannotRepeatTheSameStatus() {
        user(10, "rest@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.ACCEPTED);        // ACCEPTED -> ACCEPTED

        assertEquals(409, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.ACCEPTED)));
    }

    @Test
    void deliveredOrderIsFinal() {
        user(99, "admin@x.com", Role.ADMIN);
        orderInStatus(OrderStatus.DELIVERED);

        assertEquals(409, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "admin@x.com", OrderStatus.CANCELLED)));
    }

    @Test
    void unknownOrderGives404() {
        user(10, "rest@x.com", Role.RESTAURANT);
        when(orderRepository.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.empty());

        assertEquals(404, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.ACCEPTED)));
    }

    // ================ IDEMPOTENT ORDER CREATION ================

    private CreateOrderRequest newOrderRequest() {
        return new CreateOrderRequest(10L,
                new BigDecimal("18.52"), new BigDecimal("73.85"),
                new BigDecimal("250.00"));
    }

    @Test
    void sameIdempotencyKeyReturnsTheExistingOrderWithoutCreatingAnother() {
        user(1, "cust@x.com", Role.CUSTOMER);
        Order existing = orderInStatus(OrderStatus.PLACED);
        when(orderRepository.findByCustomerIdAndIdempotencyKey(1L, "key-1"))
                .thenReturn(Optional.of(existing));

        OrderResponse r = orderService.createOrder("cust@x.com", "key-1", newOrderRequest());

        assertEquals(OrderStatus.PLACED, r.status());
        verify(orderRepository, never()).save(any());   // nothing new was saved
    }

    @Test
    void simultaneousDuplicateRequestGetsTheWinnersOrder() {
        user(1, "cust@x.com", Role.CUSTOMER);
        User restaurant = user(10, "rest@x.com", Role.RESTAURANT);
        when(userRepository.findById(10L)).thenReturn(Optional.of(restaurant));
        Order winner = orderInStatus(OrderStatus.PLACED);

        // 1st lookup (step 4): nothing yet.  2nd lookup (after the clash): the winner's order.
        when(orderRepository.findByCustomerIdAndIdempotencyKey(1L, "key-1"))
                .thenReturn(Optional.empty(), Optional.of(winner));
        // The database rejects our insert: the UNIQUE constraint was hit.
        when(orderRepository.save(any(Order.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        OrderResponse r = orderService.createOrder("cust@x.com", "key-1", newOrderRequest());

        assertEquals(OrderStatus.PLACED, r.status());   // no error: we got the winner's order
    }

    @Test
    void nonCustomerCannotCreateOrders() {
        user(10, "rest@x.com", Role.RESTAURANT);

        assertEquals(403, statusOf(() ->
                orderService.createOrder("rest@x.com", "key-1", newOrderRequest())));
    }

    // ================= PAYMENT RULE (M6): accept only after payment =================

    @Test
    void unpaidOrderCannotBeAcceptedWhenPaymentIsRequired() {
        user(10, "rest@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.PLACED);
        when(paymentPolicy.mustBePaidBeforeAccept()).thenReturn(true);

        assertEquals(409, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.ACCEPTED)));
    }

    @Test
    void adminCannotSkipPaymentEither() {
        user(99, "admin@x.com", Role.ADMIN);
        orderInStatus(OrderStatus.PLACED);
        when(paymentPolicy.mustBePaidBeforeAccept()).thenReturn(true);

        assertEquals(409, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "admin@x.com", OrderStatus.ACCEPTED)));
    }

    @Test
    void paidOrderCanBeAccepted() {
        user(10, "rest@x.com", Role.RESTAURANT);
        Order order = orderInStatus(OrderStatus.PLACED);
        order.markPaid(new BigDecimal("250.00"), java.time.Instant.parse("2026-12-27T10:00:00Z"));
        when(paymentPolicy.mustBePaidBeforeAccept()).thenReturn(true);

        OrderResponse r = orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.ACCEPTED);

        assertEquals(OrderStatus.ACCEPTED, r.status());
        assertEquals(true, r.paid());
    }

    @Test
    void paymentRuleCanBeSwitchedOff() {
        user(10, "rest@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.PLACED);
        when(paymentPolicy.mustBePaidBeforeAccept()).thenReturn(false);

        OrderResponse r = orderService.updateStatus(ORDER_ID, "rest@x.com", OrderStatus.ACCEPTED);

        assertEquals(OrderStatus.ACCEPTED, r.status());
        assertEquals(false, r.paid());
    }

    @Test
    void unpaidOrderCanStillBeCancelled() {
        user(1, "cust@x.com", Role.CUSTOMER);
        orderInStatus(OrderStatus.PLACED);
        lenient().when(paymentPolicy.mustBePaidBeforeAccept()).thenReturn(true);

        OrderResponse r = orderService.updateStatus(ORDER_ID, "cust@x.com", OrderStatus.CANCELLED);

        assertEquals(OrderStatus.CANCELLED, r.status());
    }

    @Test
    void wrongRestaurantGets403BeforeThePaymentCheck() {
        user(11, "other@x.com", Role.RESTAURANT);
        orderInStatus(OrderStatus.PLACED);
        lenient().when(paymentPolicy.mustBePaidBeforeAccept()).thenReturn(true);

        assertEquals(403, statusOf(() ->
                orderService.updateStatus(ORDER_ID, "other@x.com", OrderStatus.ACCEPTED)));
    }
}
