
package com.tomato.live.order.enums;

import java.util.List;

public enum OrderStatus {

    PLACED,
    ACCEPTED,
    READY,
    PICKED_UP,
    DELIVERED,
    CANCELLED;

    /**
     * The statuses in which an order belongs to a rider who accepted it and has
     * not delivered it yet. A rider's "load" (capacity) and live tracking both
     * look at exactly these.
     */
    public static final List<OrderStatus> ASSIGNED_TO_RIDER = List.of(READY, PICKED_UP);

    public boolean canTransitionTo(OrderStatus nextStatus) {

        return switch (this) {

            case PLACED ->
                    nextStatus == ACCEPTED ||
                    nextStatus == CANCELLED;

            case ACCEPTED ->
                    nextStatus == READY ||
                    nextStatus == CANCELLED;

            case READY ->
                    nextStatus == PICKED_UP;

            case PICKED_UP ->
                    nextStatus == DELIVERED;

            case DELIVERED, CANCELLED ->
                    false;
        };
    }
}
