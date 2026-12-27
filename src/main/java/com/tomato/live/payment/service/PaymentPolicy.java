package com.tomato.live.payment.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The payment rule in one place: must an order be paid before the restaurant
 * may accept it? (The contest says yes.) The switch exists so the rule can be
 * turned off for experiments: environment variable REQUIRE_PAYMENT_BEFORE_ACCEPT=false.
 */
@Component
public class PaymentPolicy {

    private final boolean requirePaymentBeforeAccept;

    public PaymentPolicy(
            @Value("${app.payments.require-payment-before-accept:true}") boolean requirePaymentBeforeAccept) {
        this.requirePaymentBeforeAccept = requirePaymentBeforeAccept;
    }

    public boolean mustBePaidBeforeAccept() {
        return requirePaymentBeforeAccept;
    }
}
