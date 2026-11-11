package com.shop.payment.stripe;

// The payment page Stripe created: its id (cs_test_..., every webhook about it carries this id) and its address,
// where the customer pays
public record CheckoutPage(String sessionId, String url) {
}
