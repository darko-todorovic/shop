package com.shop.order.cart;

import java.math.BigDecimal;

// One line of the customer's cart. The name and price are catalog's current ones: cart asks catalog for them
// whenever the cart is read
public record CartLine(Long productId, String name, BigDecimal unitPrice, int quantity) {
}
