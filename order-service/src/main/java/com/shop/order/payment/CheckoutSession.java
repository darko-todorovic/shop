package com.shop.order.payment;

// payment-service's answer: Stripe's id for the page (cs_test_...) and its address, where the customer pays.
// order's own copy of the fields it reads
public record CheckoutSession(Long orderId, String sessionId, String checkoutUrl) {
}
