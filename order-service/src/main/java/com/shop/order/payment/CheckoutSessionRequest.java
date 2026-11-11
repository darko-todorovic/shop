package com.shop.order.payment;

import java.math.BigDecimal;
import java.util.List;

// What order sends to payment-service: the order's id, and the lines the customer sees and pays on Stripe's page.
// order's own copy (services share no code), with the same JSON field names as payment's
public record CheckoutSessionRequest(Long orderId, List<Item> items) {

    public record Item(String name, BigDecimal unitPrice, int quantity) {
    }
}
