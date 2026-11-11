package com.shop.payment.event;

import java.time.Instant;
import java.util.UUID;

// The event "the order will not be paid": its payment page expired unpaid. Sent as JSON to payments.failed, with the
// order's id as the key. The order is then cancelled and its stock released (Phase 9)
public record PaymentFailed(
        UUID eventId,       // derived from Stripe's event id, like PaymentSucceeded's
        Instant occurredAt,
        Long orderId,
        String reason) {    // "expired": the only way a payment fails so far
}
