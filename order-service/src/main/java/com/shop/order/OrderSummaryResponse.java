package com.shop.order;

import java.math.BigDecimal;
import java.time.Instant;

// One order in the "my orders" list: without its items, so listing orders never loads them
public record OrderSummaryResponse(Long id, OrderStatus status, BigDecimal total, Instant createdAt) {

    static OrderSummaryResponse from(Order order) {
        return new OrderSummaryResponse(order.getId(), order.getStatus(), order.getTotal(), order.getCreatedAt());
    }
}
