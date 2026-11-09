package com.shop.payment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

// Both lookups use a UNIQUE column, so each finds at most one payment (and is fast: a unique constraint has an index)
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    // ... where order_id = ?: the payment page order-service already asked for (step 8.3, a retry finds it)
    Optional<Payment> findByOrderId(Long orderId);

    // ... where stripe_session_id = ?: the payment a Stripe webhook is about (step 8.5)
    Optional<Payment> findByStripeSessionId(String stripeSessionId);
}
