package com.shop.payment.event;

// Kafka did not confirm an event in time (not reachable, too slow). Temporary: the webhook that caused it is rolled
// back and answered 503, and Stripe sends it again later
public class PaymentEventNotPublishedException extends RuntimeException {

    public PaymentEventNotPublishedException(String message, Throwable cause) {
        super(message, cause);
    }
}
