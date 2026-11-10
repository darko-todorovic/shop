package com.shop.payment.stripe;

import com.stripe.StripeClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(StripeProperties.class)
class StripeConfig {

    // stripe-java's client: every request carries our secret key ("Authorization: Bearer sk_test_..."), and the
    // Stripe API version this library was built for (Stripe-Version header). One client for the whole service: it is
    // thread-safe and keeps its connections open between requests.
    // No automatic retries (the library's default): a retry would add up to the read timeout again to the time order
    // waits. order retries itself when needed, and gets the same page thanks to the idempotency key (StripeCheckout)
    @Bean
    StripeClient stripeClient(StripeProperties stripe) {
        return StripeClient.builder()
                .setApiKey(stripe.secretKey())
                .setApiBase(stripe.apiBase())
                .setConnectTimeout((int) stripe.connectTimeout().toMillis())
                .setReadTimeout((int) stripe.readTimeout().toMillis())
                .build();
    }
}
