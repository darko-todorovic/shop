package com.shop.cart;

// The body of PUT /cart/items/{productId}: {"quantity": 3}
public record CartItemRequest(Integer quantity) {
}
