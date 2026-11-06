package com.shop.order.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// The event "an order was placed": its stock is reserved and it waits for payment. Sent as JSON to the topic
// orders.placed. This record is order's own: a consumer (cart, step 7.3) has its own copy of the fields it needs
public record OrderPlaced(
        UUID eventId,         // unique for each event, so a consumer can tell a repeated message from a new one
        Instant occurredAt,   // when it happened, not when someone reads it
        Long orderId,
        String customerId,    // the customer's Keycloak id (the token's "sub"): whose cart to clear
        List<Item> items) {

    // A new event: a new id, and the current time
    public OrderPlaced(Long orderId, String customerId, List<Item> items) {
        this(UUID.randomUUID(), Instant.now(), orderId, customerId, items);
    }

    public record Item(Long productId, int quantity) {
    }
}
