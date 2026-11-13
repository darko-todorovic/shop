package com.shop.order.saga;

import java.time.Instant;
import java.util.UUID;

// payment-service's event "the order was paid", from the topic payments.succeeded. order's own copy, with only the
// fields order reads: the JSON has more (paymentId, amount, currency), and Jackson skips those
record PaymentSucceeded(
        UUID eventId,         // payment's id for this event: the same id when the event is delivered again
        Instant occurredAt,   // when Stripe saw the payment
        Long orderId) {
}
