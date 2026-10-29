package com.shop.catalog.reservation;

import java.util.List;

// What is reserved for an order: the same answer for the first request and for any repetition of it
public record ReservationResponse(Long orderId, List<ReservedItem> items) {

    public record ReservedItem(Long productId, int quantity, ReservationStatus status) {
    }

    static ReservationResponse from(long orderId, List<StockReservation> reservations) {
        return new ReservationResponse(orderId, reservations.stream()
                .map(r -> new ReservedItem(r.getProductId(), r.getQuantity(), r.getStatus()))
                .toList());
    }
}
