package com.tomato.live.payment.dto;

/**
 * What we answer the provider. HTTP 200 + "received": true means "we have
 * dealt with this event, do not send it again". "result" says how:
 *
 *   processed        the order is now marked as paid
 *   duplicate        we had already processed this exact event id (a replay)
 *   already_paid     the order was already paid by an earlier event
 *   order_cancelled  the order was cancelled, so nothing was changed
 *   ignored          a valid event of a type we do not act on
 */
public record WebhookResponse(boolean received, String result) {

    public static WebhookResponse of(String result) {
        return new WebhookResponse(true, result);
    }
}
