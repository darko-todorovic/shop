package com.shop.cart;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

// The body of PUT /cart/items/{productId}: {"quantity": 3}.
// 0 is allowed and removes the product: a "-1" button in the shop just sends the new quantity, also when it is 0.
// Integer, not int: a missing quantity must be an error, not 0 (which would quietly remove the product)
public record CartItemRequest(@NotNull @Min(0) @Max(99) Integer quantity) {
}
