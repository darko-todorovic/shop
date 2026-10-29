package com.shop.catalog.reservation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

// What order-service sends at checkout: which order, and which products in which quantities.
// catalog cannot read order's database, so the items must come with the request; the order id labels the
// reservation, so later events (paid, cancelled) can find it.
// Example: {"orderId": 17, "items": [{"productId": 25, "quantity": 1}, {"productId": 5, "quantity": 2}]}
public record ReservationRequest(
        @NotNull Long orderId,
        // @Valid on the element type: also check the annotations inside each item
        @NotEmpty List<@Valid Item> items) {

    public record Item(@NotNull Long productId, @NotNull @Min(1) Integer quantity) {
    }
}
