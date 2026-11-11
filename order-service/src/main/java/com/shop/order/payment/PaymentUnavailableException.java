package com.shop.order.payment;

// payment-service has no running instance, does not answer (in time), or answers 5xx (for example its own 503 when
// Stripe is down). Temporary: the same request may work a moment later. -> 503
public class PaymentUnavailableException extends RuntimeException {

    public PaymentUnavailableException(Throwable cause) {
        super("payment-service is not available", cause);
    }
}
