package com.shop.order;

// Where an order is in its life (see "Order status" in docs/PLAN.md):
//
//   NEW ──stock reserved──► PENDING_PAYMENT ──payment succeeded──► PAID
//                                  └─────────payment failed──────► CANCELLED
//
// NEW is a draft: checkout saved it, but catalog has not reserved its stock (yet). The customer never sees it ("my
// orders" leaves it out); to them an order exists only from PENDING_PAYMENT on.
// Stored by NAME in the status column (@Enumerated(EnumType.STRING) in Order), so the order of the constants here
// does not matter. The names themselves must not be renamed: the database holds them, and so does its CHECK
public enum OrderStatus {
    NEW,
    PENDING_PAYMENT,
    PAID,
    CANCELLED
}
