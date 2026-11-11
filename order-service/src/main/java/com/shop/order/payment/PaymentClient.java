package com.shop.order.payment;

import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

// payment-service's endpoint for payment pages, as an interface: Spring creates the HTTP client behind it.
// Base URL and timeouts: spring.http.serviceclient.payment.* (config-repo/order-service.properties)
@HttpExchange("/internal/checkout-sessions")
public interface PaymentClient {

    // The order's payment page: created now, or the one it already has (payment keeps one per order)
    @PostExchange
    CheckoutSession openCheckoutSession(@RequestBody CheckoutSessionRequest request);
}
