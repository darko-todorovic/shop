package com.shop.payment;

import com.shop.payment.stripe.CheckoutPage;
import com.shop.payment.stripe.LineItem;
import com.shop.payment.stripe.StripeCheckout;
import com.shop.payment.stripe.StripeProperties;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

// Opens the payment page for an order: at most ONE per order, however often order asks.
// Deliberately NOT @Transactional, like order's CheckoutService: no database connection is held while waiting for
// Stripe. Each repository call is its own short transaction
@Service
public class CheckoutSessionService {

    private final PaymentRepository payments;
    private final StripeCheckout stripeCheckout;
    // The shop's currency, stored with every payment in upper case (ISO 4217: EUR)
    private final String currency;

    public CheckoutSessionService(PaymentRepository payments, StripeCheckout stripeCheckout,
                                  StripeProperties stripe) {
        this.payments = payments;
        this.stripeCheckout = stripeCheckout;
        this.currency = stripe.checkout().currency().toUpperCase(Locale.ROOT);
    }

    public CheckoutSessionResponse open(CheckoutSessionRequest request) {
        // 1. This order's page exists already (order asked before, and retries now): the same page again,
        //    without asking Stripe at all
        Optional<Payment> existing = payments.findByOrderId(request.orderId());
        if (existing.isPresent()) {
            return CheckoutSessionResponse.from(existing.get());
        }

        // 2. A new page from Stripe. No transaction is open while waiting for it
        List<LineItem> lines = request.items().stream()
                .map(item -> new LineItem(item.name(), item.unitPrice(), item.quantity()))
                .toList();
        CheckoutPage page = stripeCheckout.createPage(request.orderId(), lines);

        // 3. Remember it, waiting for the customer (PENDING)
        Payment payment = new Payment(request.orderId(), page.sessionId(), page.url(), total(lines), currency);
        try {
            payments.save(payment);
        } catch (DataIntegrityViolationException e) {
            // Two requests for the same order at the same moment: both found nothing in step 1, and both asked
            // Stripe. With the same idempotency key, Stripe gave both the SAME page; the unique order_id let only the
            // first INSERT through. So the other request's payment is this very page: answer with it. Nothing found
            // after all: the INSERT failed for another reason, a bug, which stays a 500
            return payments.findByOrderId(request.orderId()).map(CheckoutSessionResponse::from).orElseThrow(() -> e);
        }
        return CheckoutSessionResponse.from(payment);
    }

    private static BigDecimal total(List<LineItem> lines) {
        return lines.stream()
                .map(line -> line.unitPrice().multiply(BigDecimal.valueOf(line.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
