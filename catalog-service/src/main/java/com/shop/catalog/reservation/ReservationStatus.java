package com.shop.catalog.reservation;

// Where a reservation is in its life (see "Stock reservation status" in docs/PLAN.md), and the only ways it can
// move on:
//
//   RESERVED ──the order is paid──► CONFIRMED   (the stock stays taken for good)
//       └─────the order is cancelled──► RELEASED (the stock goes back)
//
// CONFIRMED and RELEASED are final. Stored by name, like OrderStatus in order-service
public enum ReservationStatus {
    RESERVED,
    CONFIRMED,
    RELEASED;

    // The arrows above, and nothing else (the same pattern as order's OrderStatus.canMoveTo)
    public boolean canMoveTo(ReservationStatus next) {
        return switch (this) {
            case RESERVED -> next == CONFIRMED || next == RELEASED;
            case CONFIRMED, RELEASED -> false;
        };
    }
}
