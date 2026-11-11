package com.shop.payment;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

// One row of the "payment" table: the Stripe payment page for one order, and how it ended
@Entity
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long orderId;

    private String stripeSessionId;

    private String checkoutUrl;

    private BigDecimal amount;

    private String currency;

    // Stored as the constant's name ("PENDING"), like OrderStatus in order-service
    @Enumerated(EnumType.STRING)
    private PaymentStatus status;

    private Instant createdAt;

    protected Payment() {
    }

    // A payment page that Stripe has just created for an order: it waits for the customer (PENDING).
    // The row is written only after Stripe answered (step 8.3), so the session id and the page's address are known
    public Payment(long orderId, String stripeSessionId, String checkoutUrl, BigDecimal amount, String currency) {
        this.orderId = orderId;
        this.stripeSessionId = stripeSessionId;
        this.checkoutUrl = checkoutUrl;
        // 2 decimals, like the column. An amount with more decimals throws instead of being rounded silently
        this.amount = amount.setScale(2);
        this.currency = currency;
        this.status = PaymentStatus.PENDING;
        // Postgres stores microseconds; without truncating, the value in memory would differ from the stored one
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    // Stripe reports the page paid (checkout.session.completed). Only a waiting payment can get there: called for a
    // payment that already ended, it is a bug, and it fails loudly
    public void succeeded() {
        requirePending();
        status = PaymentStatus.SUCCEEDED;
    }

    // Stripe reports the page expired unpaid (checkout.session.expired)
    public void failed() {
        requirePending();
        status = PaymentStatus.FAILED;
    }

    private void requirePending() {
        if (status != PaymentStatus.PENDING) {
            throw new IllegalStateException("Payment " + id + " is " + status + ", not PENDING");
        }
    }

    public Long getId() {
        return id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public String getStripeSessionId() {
        return stripeSessionId;
    }

    public String getCheckoutUrl() {
        return checkoutUrl;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
