package com.shop.catalog.reservation;

import java.util.UUID;

// order-service's event "the order was cancelled", from the topic orders.cancelled. catalog's own copy
record OrderCancelled(
        UUID eventId,
        Long orderId,
        String reason) {  // "payment-expired", or "abandoned" for a draft nobody finished (step 9.3)
}
