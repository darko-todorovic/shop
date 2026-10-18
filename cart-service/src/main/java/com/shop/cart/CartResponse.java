package com.shop.cart;

import java.math.BigDecimal;
import java.util.List;

// What GET /cart returns: whose cart it is, what is in it, and the sum of all lines
public record CartResponse(String customerId, List<CartItemResponse> items, BigDecimal total) {
}
