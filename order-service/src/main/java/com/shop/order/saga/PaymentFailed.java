package com.shop.order.saga;

import java.time.Instant;
import java.util.UUID;

// payment-service's event "the order will not be paid", from the topic payments.failed. order's own copy
record PaymentFailed(
        UUID eventId,
        Instant occurredAt,   // when the payment page expired
        Long orderId,
        String reason) {      // why: "expired" (the payment page expired unpaid) is the only reason so far
}
