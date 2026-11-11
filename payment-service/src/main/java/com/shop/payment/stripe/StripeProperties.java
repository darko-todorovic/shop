package com.shop.payment.stripe;

import com.stripe.Stripe;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

// The stripe.* settings (config-repo/payment-service.properties and payment-service-dev.properties), bound to a
// record at startup. A setting that is missing or of the wrong type stops the service right away
@ConfigurationProperties("stripe")
public record StripeProperties(
        // From the STRIPE_SECRET_KEY environment variable, never from a file in git
        String secretKey,
        // From STRIPE_WEBHOOK_SECRET, the same way: what Stripe signs its webhooks with
        String webhookSecret,
        // Stripe's API. Only tests change it, to point the client at WireMock
        @DefaultValue(Stripe.LIVE_API_BASE) String apiBase,
        Duration connectTimeout,
        Duration readTimeout,
        Checkout checkout) {

    // The payment page: in which currency, for how long, and where the customer's browser goes afterwards.
    // {orderId} in the two addresses is replaced with the order's id
    public record Checkout(String currency, Duration expiresAfter, String successUrl, String cancelUrl) {
    }
}
