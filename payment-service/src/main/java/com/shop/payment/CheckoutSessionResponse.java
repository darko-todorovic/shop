package com.shop.payment;

// The payment page for an order: order-service stores the session id with its order (step 8.4) and sends the
// customer's browser to checkoutUrl
public record CheckoutSessionResponse(Long orderId, String sessionId, String checkoutUrl) {

    static CheckoutSessionResponse from(Payment payment) {
        return new CheckoutSessionResponse(payment.getOrderId(), payment.getStripeSessionId(), payment.getCheckoutUrl());
    }
}
