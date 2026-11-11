package com.shop.payment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Payment against a real PostgreSQL: the entity matches the Flyway table, both lookups work, and the two UNIQUE
// columns keep out a second payment for an order and a second row for a Stripe page.
// Each test uses its own order ids and session ids, so nothing has to be cleaned up between tests
@IntegrationTest
class PaymentRepositoryIntegrationTest {

    // Different order ids for every payment the tests create (the column is UNIQUE)
    private static final AtomicLong NEXT_ORDER_ID = new AtomicLong(1000);

    @Autowired
    PaymentRepository payments;

    // Plain SQL, to look at the row itself instead of what Hibernate makes of it
    @Autowired
    JdbcClient jdbc;

    @Test
    void aNewPaymentWaitsForTheCustomer() {
        Payment saved = payments.save(aPayment(NEXT_ORDER_ID.getAndIncrement(), "cs_test_a1"));

        assertThat(jdbc.sql("select status, amount, currency from payment where id = ?")
                .param(saved.getId()).query().singleRow())
                .containsEntry("status", "PENDING") // the name, not a number
                .containsEntry("amount", new BigDecimal("134.97"))
                .containsEntry("currency", "EUR");
    }

    @Test
    void foundByItsOrderAndByItsStripePage() {
        long orderId = NEXT_ORDER_ID.getAndIncrement();
        Payment saved = payments.save(aPayment(orderId, "cs_test_b2"));

        // Both lookups read the row from the database (each repository call is its own transaction)
        Payment byOrder = payments.findByOrderId(orderId).orElseThrow();
        assertThat(byOrder.getId()).isEqualTo(saved.getId());
        assertThat(byOrder.getCheckoutUrl()).isEqualTo("https://checkout.stripe.com/c/pay/cs_test_b2");
        assertThat(byOrder.getCreatedAt()).isEqualTo(saved.getCreatedAt());
        assertThat(payments.findByStripeSessionId("cs_test_b2")).map(Payment::getOrderId).contains(orderId);
        assertThat(payments.findByOrderId(-1L)).isEmpty();
    }

    // One payment per order: a second one for the same order is refused by the database itself
    @Test
    void anOrderHasOnlyOnePayment() {
        long orderId = NEXT_ORDER_ID.getAndIncrement();
        payments.save(aPayment(orderId, "cs_test_c3"));

        assertThatThrownBy(() -> payments.save(aPayment(orderId, "cs_test_c4")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // One row per Stripe page: two payments can never point at the same page
    @Test
    void aStripePageBelongsToOnePayment() {
        payments.save(aPayment(NEXT_ORDER_ID.getAndIncrement(), "cs_test_d5"));

        assertThatThrownBy(() -> payments.save(aPayment(NEXT_ORDER_ID.getAndIncrement(), "cs_test_d5")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // What step 8.3 will store after Stripe has created the page: 3 x 44.99 = 134.97 euros
    private static Payment aPayment(long orderId, String sessionId) {
        return new Payment(orderId, sessionId, "https://checkout.stripe.com/c/pay/" + sessionId,
                new BigDecimal("134.97"), "EUR");
    }
}
