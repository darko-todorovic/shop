package com.shop.order.cart;

import java.util.List;

// order's OWN copy of cart-service's answer, with only what checkout needs: the lines. cart's answer has more
// (customerId, total, each line's lineTotal): Jackson ignores the fields these records do not have, so cart can add
// fields without breaking order. order calculates totals itself, from the prices it copies into the order
public record CartContents(List<CartLine> items) {
}
