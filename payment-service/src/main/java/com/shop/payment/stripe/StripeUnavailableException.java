package com.shop.payment.stripe;

// Stripe cannot be reached, does not answer in time, has a problem of its own (5xx) or asks us to slow down (429).
// Temporary: the same request may work a moment later. -> 503 (step 8.3b)
public class StripeUnavailableException extends RuntimeException {

    public StripeUnavailableException(Throwable cause) {
        super("Stripe is not available", cause);
    }
}
