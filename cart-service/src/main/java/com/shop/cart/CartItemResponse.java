package com.shop.cart;

// One line of the cart: which product, and how many of it
public record CartItemResponse(Long productId, int quantity) {
}
