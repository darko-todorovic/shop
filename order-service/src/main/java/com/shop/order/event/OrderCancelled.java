package com.shop.order.event;

import java.time.Instant;
import java.util.UUID;

// The event "an order was cancelled": it will never be paid. Sent as JSON to the topic orders.cancelled, with the
// order's id as the key. catalog releases the stock reserved for it (step 9.2)
public record OrderCancelled(
        UUID eventId,         // derived from the event that cancelled it, like OrderPaid's
        Instant occurredAt,
        Long orderId,
        String reason) {      // why: "payment-expired" (the payment page expired unpaid) so far
}
