package com.shop.payment.stripe;

import java.math.BigDecimal;

// One line on Stripe's payment page: what the customer sees and pays for. The price in euros, like in the shop
public record LineItem(String name, BigDecimal unitPrice, int quantity) {
}
