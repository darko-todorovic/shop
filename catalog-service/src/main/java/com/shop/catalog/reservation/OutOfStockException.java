package com.shop.catalog.reservation;

import java.util.List;

// At least one product of an order does not have enough stock, so nothing was reserved. -> 409, with every
// missing product, so order-service can tell the customer exactly what is missing
public class OutOfStockException extends RuntimeException {

    // A product that does not exist (deleted since it went into the cart) has 0 available
    public record Shortage(Long productId, int requested, int available) {
    }

    private final List<Shortage> shortages;

    public OutOfStockException(long orderId, List<Shortage> shortages) {
        super("Not enough stock for order " + orderId);
        this.shortages = List.copyOf(shortages);
    }

    public List<Shortage> getShortages() {
        return shortages;
    }
}
