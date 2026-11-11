package com.shop.payment;

// How a payment page ends. Stored by name (VARCHAR), never by position
public enum PaymentStatus {
    // Stripe's page exists and waits for the customer
    PENDING,
    // The customer paid (Stripe's webhook checkout.session.completed, step 8.5)
    SUCCEEDED,
    // The page expired without a payment (Stripe's webhook checkout.session.expired, step 8.5)
    FAILED
}
