package com.shop.order;

// Where an order is in its life (see "Order status" in docs/PLAN.md):
//
//   PENDING_PAYMENT ──payment succeeded──► PAID
//          └─────────payment failed──────► CANCELLED
//
// Stored by NAME in the status column (@Enumerated(EnumType.STRING) in Order), so the order of the constants here
// does not matter. The names themselves must not be renamed: the database holds them, and so does its CHECK
public enum OrderStatus {
    PENDING_PAYMENT,
    PAID,
    CANCELLED
}
