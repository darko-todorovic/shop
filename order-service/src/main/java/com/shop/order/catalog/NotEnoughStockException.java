package com.shop.order.catalog;

import java.util.List;

// catalog does not have enough stock for at least one product of the order, so it reserved NOTHING (all or nothing).
// A definite answer: the same request will fail again until stock comes back
public class NotEnoughStockException extends RuntimeException {

    // As catalog reports it; a product that no longer exists has 0 available
    public record Shortage(Long productId, int requested, int available) {
    }

    private final List<Shortage> shortages;

    public NotEnoughStockException(List<Shortage> shortages) {
        super("Not enough stock");
        this.shortages = List.copyOf(shortages);
    }

    public List<Shortage> getShortages() {
        return shortages;
    }
}
