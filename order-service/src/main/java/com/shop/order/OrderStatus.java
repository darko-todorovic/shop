package com.shop.order;

// Where an order is in its life (see "Order status" in docs/PLAN.md), and the only ways it can move on:
//
//   NEW ──stock reserved──► PENDING_PAYMENT ──payment succeeded──► PAID
//    │                             └─────────payment failed──────► CANCELLED
//    └──────payment failed, or abandoned (step 9.3)──────────────► CANCELLED
//
// NEW is a draft: checkout saved it, but catalog has not reserved its stock (yet). The customer never sees it ("my
// orders" leaves it out); to them an order exists only from PENDING_PAYMENT on.
// PAID and CANCELLED are final: nothing comes after them.
// Stored by NAME in the status column (@Enumerated(EnumType.STRING) in Order), so the order of the constants here
// does not matter. The names themselves must not be renamed: the database holds them, and so does its CHECK
public enum OrderStatus {
    NEW,
    PENDING_PAYMENT,
    PAID,
    CANCELLED;

    // The arrows of the diagram above, and nothing else. Order asks this before every change of status.
    // A switch over an enum without "default" must name every constant, or it does not compile: a new status cannot
    // be added without deciding where it may go
    public boolean canMoveTo(OrderStatus next) {
        return switch (this) {
            case NEW -> next == PENDING_PAYMENT || next == CANCELLED;
            case PENDING_PAYMENT -> next == PAID || next == CANCELLED;
            case PAID, CANCELLED -> false;
        };
    }
}
