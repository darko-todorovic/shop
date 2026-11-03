package com.shop.cart.order;

import java.util.List;

// order-service's event "an order was placed", as cart reads it from the topic orders.placed.
// Cart's OWN class, not order's: services share no code, only the JSON. So it has only the fields cart needs;
// the other fields in the JSON (eventId, occurredAt, each item's quantity) are simply skipped
public record OrderPlaced(Long orderId, String customerId, List<Item> items) {

    public record Item(Long productId) {
    }
}
