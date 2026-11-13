package com.shop.catalog.reservation;

import java.util.UUID;

// order-service's event "the order was paid", from the topic orders.paid. catalog's own copy, with only the fields
// it reads: the JSON has more (occurredAt, customerId, items, total), and Jackson skips those. catalog knows the
// order's items already, from its reservations
record OrderPaid(UUID eventId, Long orderId) {
}
