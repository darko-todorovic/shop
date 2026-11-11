package com.shop.payment;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// A plain unit test: no Spring, no database. How a payment's status may change
class PaymentTest {

    @Test
    void aNewPaymentWaits() {
        assertThat(aPayment().getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void aWaitingPaymentCanSucceedOrFail() {
        Payment paid = aPayment();
        paid.succeeded();
        assertThat(paid.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);

        Payment expired = aPayment();
        expired.failed();
        assertThat(expired.getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    // A payment that has ended cannot change again: that would be a bug (an event handled twice, for example)
    @Test
    void anEndedPaymentCannotChangeAgain() {
        Payment paid = aPayment();
        paid.succeeded();

        assertThatThrownBy(paid::succeeded)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageEndingWith("is SUCCEEDED, not PENDING");
        assertThatThrownBy(paid::failed).isInstanceOf(IllegalStateException.class);
    }

    private static Payment aPayment() {
        return new Payment(41, "cs_test_a1", "https://checkout.stripe.com/c/pay/cs_test_a1", new BigDecimal("44.99"),
                "EUR");
    }
}
