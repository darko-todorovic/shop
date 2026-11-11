package com.shop.payment.stripe;

import com.stripe.StripeClient;
import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.ApiException;
import com.stripe.exception.RateLimitException;
import com.stripe.exception.StripeException;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.param.checkout.SessionCreateParams;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

// The adapter between payment-service and Stripe, like StockReservations in order: the rest of payment-service calls
// one method with its own types, and never sees stripe-java's classes or exceptions
@Component
public class StripeCheckout {

    private final StripeClient stripe;
    private final StripeProperties.Checkout settings;

    public StripeCheckout(StripeClient stripe, StripeProperties properties) {
        this.stripe = stripe;
        this.settings = properties.checkout();
    }

    // Asks Stripe for a payment page (a Checkout Session) for this order: POST https://api.stripe.com/v1/checkout/sessions
    public CheckoutPage createPage(long orderId, List<LineItem> items) {
        SessionCreateParams.Builder page = SessionCreateParams.builder()
                // A one-time payment (Stripe's other modes are subscriptions and saving a card for later)
                .setMode(SessionCreateParams.Mode.PAYMENT)
                // Where the customer's browser goes afterwards. It proves nothing: only the webhook does (step 8.5)
                .setSuccessUrl(settings.successUrl().replace("{orderId}", Long.toString(orderId)))
                .setCancelUrl(settings.cancelUrl().replace("{orderId}", Long.toString(orderId)))
                // In seconds since 1970 (Unix time), like every time in Stripe's API
                .setExpiresAt(Instant.now().plus(settings.expiresAfter()).getEpochSecond())
                // Our own data, stored with the page and sent back in every webhook about it: which order was paid
                .putMetadata("orderId", Long.toString(orderId));
        items.forEach(item -> page.addLineItem(lineItem(item)));

        // Stripe's own idempotency key. If this request is sent twice for the same order (its answer got lost, order
        // retried), Stripe answers the second time with the SAME page instead of creating another one. Stripe
        // remembers a key for 24 hours
        RequestOptions sameOrderSamePage = RequestOptions.builder()
                .setIdempotencyKey("checkout-session-order-" + orderId)
                .build();

        try {
            Session session = stripe.v1().checkout().sessions().create(page.build(), sameOrderSamePage);
            return new CheckoutPage(session.getId(), session.getUrl());
        } catch (ApiConnectionException | ApiException | RateLimitException e) {
            // No answer, too slow, a problem on Stripe's side (5xx) or too many requests (429): temporary
            throw new StripeUnavailableException(e);
        } catch (StripeException e) {
            // Stripe refused the request itself: a wrong key (401), a parameter it does not accept (400), the same
            // idempotency key with different content. That is a bug or a wrong setting, not a temporary problem -> 500
            throw new IllegalStateException("Stripe refused the payment page for order " + orderId, e);
        }
    }

    // A line with its own price, created on the fly ("price_data"): the shop's products are not set up in Stripe
    private SessionCreateParams.LineItem lineItem(LineItem item) {
        return SessionCreateParams.LineItem.builder()
                .setQuantity((long) item.quantity())
                .setPriceData(SessionCreateParams.LineItem.PriceData.builder()
                        .setCurrency(settings.currency())
                        .setUnitAmount(cents(item.unitPrice()))
                        .setProductData(SessionCreateParams.LineItem.PriceData.ProductData.builder()
                                .setName(item.name())
                                .build())
                        .build())
                .build();
    }

    // Stripe counts in the currency's smallest unit: 44.99 euros -> 4499 cents. longValueExact() throws instead of
    // rounding when an amount has more than 2 decimals (that would be a bug somewhere before)
    private static long cents(BigDecimal euros) {
        return euros.movePointRight(2).longValueExact();
    }
}
