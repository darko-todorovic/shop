package com.shop.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

// One order with its items, what GET /orders/{id} returns. A record, never the Order entity itself: the entity's
// items point back to their order, and Jackson would write order -> items -> order -> ... until the stack overflows
public record OrderResponse(Long id, OrderStatus status, BigDecimal total, Instant createdAt,
                            List<OrderItemResponse> items, String checkoutUrl) {

    static OrderResponse from(Order order) {
        return new OrderResponse(order.getId(), order.getStatus(), order.getTotal(), order.getCreatedAt(),
                order.getItems().stream().map(OrderItemResponse::from).toList(), payHere(order));
    }

    // Stripe's page, but only while the order waits for its payment: a paid page cannot be paid again, and an expired
    // one shows nothing but "expired". null otherwise (and for orders placed before step 8.4)
    private static String payHere(Order order) {
        return order.getStatus() == OrderStatus.PENDING_PAYMENT ? order.getCheckoutUrl() : null;
    }
}
