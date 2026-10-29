package com.shop.order.catalog;

import java.util.List;

// What catalog's reservation endpoint expects, as order's own record (services share no code):
// {"orderId": 17, "items": [{"productId": 25, "quantity": 1}]}
public record StockReservationRequest(Long orderId, List<Item> items) {

    public record Item(Long productId, int quantity) {
    }
}
