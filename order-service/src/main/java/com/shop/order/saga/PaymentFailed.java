package com.shop.order.saga;

import java.util.UUID;

// payment-service's event "the order will not be paid", from the topic payments.failed. order's own copy, with only
// the fields order reads (the JSON also has occurredAt)
record PaymentFailed(
        UUID eventId,
        Long orderId,
        String reason) {  // why: "expired" (the payment page expired unpaid) is the only reason so far
}
