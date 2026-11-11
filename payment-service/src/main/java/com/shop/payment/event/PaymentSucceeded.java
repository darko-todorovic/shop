package com.shop.payment.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

// The event "the order was paid": Stripe confirmed the payment on its page. Sent as JSON to payments.succeeded, with
// the order's id as the key. payment's own class: a consumer (order, step 9.1) has its own copy of what it reads
public record PaymentSucceeded(
        // Derived from Stripe's event id (PaymentEvents.eventIdFor): if the same Stripe event is handled again, this
        // event is sent again with the SAME id, so a consumer can tell a repeat from a new event
        UUID eventId,
        Instant occurredAt,  // when Stripe saw the payment, not when we read about it
        Long orderId,
        Long paymentId,      // payment's own id for it (the payment table)
        BigDecimal amount,
        String currency) {
}
