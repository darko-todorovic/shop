package com.shop.order.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// The event "an order was paid". Sent as JSON to the topic orders.paid, with the order's id as the key. catalog
// confirms the order's stock reservation (step 9.2); notification emails the customer (step 9.4). Each of them has
// its own copy of the fields it reads
public record OrderPaid(
        UUID eventId,         // derived from payment's event id: the same id whenever that event is handled again
        Instant occurredAt,   // when the payment happened (payment's occurredAt), not when order heard about it
        Long orderId,
        String customerId,
        String customerEmail, // where notification sends the confirmation; null when the token had no email
        List<Item> items,
        BigDecimal total) {

    // What was bought, as the customer sees it in the order (and in the email)
    public record Item(Long productId, String productName, BigDecimal unitPrice, int quantity) {
    }
}
