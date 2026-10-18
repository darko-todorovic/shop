package com.shop.cart;

import java.math.BigDecimal;

// One line of the cart: which product, its current name and price (from catalog), how many, and what they cost
public record CartItemResponse(Long productId, String name, BigDecimal unitPrice, int quantity, BigDecimal lineTotal) {
}
