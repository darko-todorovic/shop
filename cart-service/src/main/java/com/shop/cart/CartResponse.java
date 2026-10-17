package com.shop.cart;

import java.util.List;

// What GET /cart returns: whose cart it is, and what is in it
public record CartResponse(String customerId, List<CartItemResponse> items) {
}
