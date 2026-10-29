package com.shop.catalog.reservation;

// Where a reservation is in its life (see "Stock reservation status" in docs/PLAN.md):
//
//   RESERVED ──the order is paid──► CONFIRMED   (the stock stays taken for good)
//       └─────the order is cancelled──► RELEASED (the stock goes back)
//
// Stored by name, like OrderStatus in order-service. Confirming and releasing come with the events in Phase 9
public enum ReservationStatus {
    RESERVED,
    CONFIRMED,
    RELEASED
}
