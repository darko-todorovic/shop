package com.shop.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

// One order with its items, what GET /orders/{id} returns. A record, never the Order entity itself: the entity's
// items point back to their order, and Jackson would write order -> items -> order -> ... until the stack overflows
public record OrderResponse(Long id, OrderStatus status, BigDecimal total, Instant createdAt,
                            List<OrderItemResponse> items) {

    static OrderResponse from(Order order) {
        return new OrderResponse(order.getId(), order.getStatus(), order.getTotal(), order.getCreatedAt(),
                order.getItems().stream().map(OrderItemResponse::from).toList());
    }
}
