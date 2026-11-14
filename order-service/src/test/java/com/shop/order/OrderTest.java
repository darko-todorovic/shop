package com.shop.order;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

// The rules the Order aggregate keeps, as a plain unit test: no Spring, no database
class OrderTest {

    @Test
    void aNewOrderIsADraftWithoutItems() {
        Order order = new Order("alice-id", "alice@example.com", UUID.randomUUID());

        assertThat(order.getStatus()).isEqualTo(OrderStatus.NEW);
        assertThat(order.getItems()).isEmpty();
        assertThat(order.getTotal()).isEqualTo(new BigDecimal("0.00"));
        assertThat(order.getPlacedAt()).isNull();
    }

    // Stock reserved and a payment page ready: the draft waits for its payment on that page
    @Test
    void aPaymentPageMakesTheDraftWaitForPayment() {
        Order order = new Order("alice-id", "alice@example.com", UUID.randomUUID());

        order.awaitPayment("cs_test_a1", "https://checkout.stripe.com/c/pay/cs_test_a1");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(order.getPaymentSessionId()).isEqualTo("cs_test_a1");
        assertThat(order.getCheckoutUrl()).isEqualTo("https://checkout.stripe.com/c/pay/cs_test_a1");
        assertThat(order.getPlacedAt()).isNotNull();
    }

    // Only a draft can start waiting for its payment. A second call is a bug in checkout: it must not go unnoticed
    @Test
    void onlyADraftCanStartWaitingForPayment() {
        Order order = new Order("alice-id", "alice@example.com", UUID.randomUUID());
        order.awaitPayment("cs_test_a1", "https://checkout.stripe.com/c/pay/cs_test_a1");

        assertThatThrownBy(() -> order.awaitPayment("cs_test_b2", "https://checkout.stripe.com/c/pay/cs_test_b2"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageEndingWith("cannot go from PENDING_PAYMENT to PENDING_PAYMENT");
        assertThat(order.getPaymentSessionId()).isEqualTo("cs_test_a1");
    }

    @Test
    void aSuccessfulPaymentMakesTheOrderPaid() {
        Order order = waitingForPayment();

        order.markPaid();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void aFailedPaymentCancelsTheOrder() {
        Order order = waitingForPayment();

        order.cancel();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    // A draft whose payment page expired (the customer never got it), or that nobody finished (step 9.3)
    @Test
    void aDraftCanBeCancelled() {
        Order order = new Order("alice-id", "alice@example.com", UUID.randomUUID());

        order.cancel();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getPlacedAt()).isNull(); // it never became an order for its customer
    }

    // A draft has no payment page, so nobody can have paid for it
    @Test
    void aDraftCannotBePaid() {
        Order order = new Order("alice-id", "alice@example.com", UUID.randomUUID());

        assertThatThrownBy(order::markPaid)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageEndingWith("cannot go from NEW to PAID");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.NEW);
    }

    // Money taken for an order that no longer exists (its stock may already be sold to someone else): a refund
    // case for a person, never something to paper over
    @Test
    void aCancelledOrderCannotBePaid() {
        Order order = waitingForPayment();
        order.cancel();

        assertThatThrownBy(order::markPaid)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageEndingWith("cannot go from CANCELLED to PAID");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void aPaidOrderCannotBeCancelled() {
        Order order = waitingForPayment();
        order.markPaid();

        assertThatThrownBy(order::cancel)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageEndingWith("cannot go from PAID to CANCELLED");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
    }

    private static Order waitingForPayment() {
        Order order = new Order("alice-id", "alice@example.com", UUID.randomUUID());
        order.awaitPayment("cs_test_a1", "https://checkout.stripe.com/c/pay/cs_test_a1");
        return order;
    }

    // isEqualTo on BigDecimal also compares the scale: 79.8 is NOT equal to 79.80. So these checks also prove
    // that every amount has exactly 2 decimals, like the NUMERIC columns
    @Test
    void theTotalIsTheSumOfAllLines() {
        Order order = new Order("alice-id", "alice@example.com", UUID.randomUUID());

        order.addItem(5, "Clean Code", new BigDecimal("39.9"), 2);
        order.addItem(6, "Chess Set", new BigDecimal("59.00"), 1);

        assertThat(order.getItems())
                .extracting(OrderItem::getUnitPrice, OrderItem::getLineTotal)
                .containsExactly(
                        tuple(new BigDecimal("39.90"), new BigDecimal("79.80")),
                        tuple(new BigDecimal("59.00"), new BigDecimal("59.00")));
        assertThat(order.getTotal()).isEqualTo(new BigDecimal("138.80"));
    }

    // With double, 0.1 + 0.2 is 0.30000000000000004: binary fractions cannot hold most decimal amounts exactly.
    // BigDecimal calculates in decimal, so ten items at 0.10 cost exactly 1.00
    @Test
    void moneyAddsUpExactly() {
        Order order = new Order("alice-id", "alice@example.com", UUID.randomUUID());

        order.addItem(5, "Sticker", new BigDecimal("0.10"), 10);
        order.addItem(6, "Pencil", new BigDecimal("0.20"), 1);

        assertThat(order.getTotal()).isEqualTo(new BigDecimal("1.20"));
    }

    @Test
    void aPriceWithMoreThanTwoDecimalsIsRejectedNotRounded() {
        Order order = new Order("alice-id", "alice@example.com", UUID.randomUUID());

        assertThatThrownBy(() -> order.addItem(5, "Clean Code", new BigDecimal("39.905"), 1))
                .isInstanceOf(ArithmeticException.class);
    }

    // The list cannot be changed from outside: adding or removing there would skip addItem() and break the total
    @Test
    void itemsCanOnlyBeChangedThroughTheOrder() {
        Order order = new Order("alice-id", "alice@example.com", UUID.randomUUID());
        order.addItem(5, "Clean Code", new BigDecimal("39.90"), 1);

        assertThatThrownBy(() -> order.getItems().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
