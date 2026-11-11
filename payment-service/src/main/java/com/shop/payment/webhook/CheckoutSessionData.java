package com.shop.payment.webhook;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

// The few fields of a Checkout Session that payment reads from an event, read from the event's raw JSON: the page's id
// (cs_test_...), whether it is paid, and our own metadata (orderId). Everything else in Stripe's JSON is skipped, and
// so is the API version the event was written in (StripeEventHandler)
record CheckoutSessionData(
        String id,
        // "paid", or "unpaid" for payment methods that settle later (they send their own event when they do)
        @JsonProperty("payment_status") String paymentStatus,
        Map<String, String> metadata) {
}
