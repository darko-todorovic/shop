package com.shop.order;

import java.math.BigDecimal;

// One line of an order, in the same shape as a cart line (cart-service's CartItemResponse), so a client can show
// both the same way. The name and price are the ones from the moment of purchase
public record OrderItemResponse(Long productId, String name, BigDecimal unitPrice, int quantity,
                                BigDecimal lineTotal) {

    static OrderItemResponse from(OrderItem item) {
        return new OrderItemResponse(item.getProductId(), item.getProductName(), item.getUnitPrice(),
                item.getQuantity(), item.getLineTotal());
    }
}
