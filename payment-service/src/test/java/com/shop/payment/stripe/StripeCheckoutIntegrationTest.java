package com.shop.payment.stripe;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.shop.payment.TestcontainersConfiguration;
import com.stripe.exception.AuthenticationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// StripeCheckout with the real stripe-java client, as Spring builds it from the stripe.* settings, sending real HTTP
// requests. WireMock plays Stripe's API: it answers like Stripe (also with Stripe's errors) and records every request,
// so the test sees exactly what payment-service sends to Stripe. Nothing reaches the real Stripe
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class StripeCheckoutIntegrationTest {

    @RegisterExtension
    static WireMockExtension stripe = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @DynamicPropertySource
    static void stripeIsWireMock(DynamicPropertyRegistry registry) {
        registry.add("stripe.api-base", stripe::baseUrl);
        registry.add("stripe.secret-key", () -> "sk_test_fake-key");
        // Shorter than config-repo's 5 s, so the "too slow" test is quick. Not much shorter: the first request
        // through stripe-java in a fresh JVM is slow (it loads its classes and its JSON library), and in a full build,
        // with the machine busy, 500 ms was not enough for it
        registry.add("stripe.read-timeout", () -> "2s");
    }

    private static final List<LineItem> TWO_BOOKS = List.of(
            new LineItem("Spring in Action", new BigDecimal("44.99"), 3),
            new LineItem("Kafka: The Definitive Guide", new BigDecimal("42.50"), 1));

    @Autowired
    StripeCheckout checkout;

    @Test
    void asksStripeForAPaymentPage() {
        // Only the fields we read; a real Checkout Session has about 80 (stripe-java skips the missing ones)
        stripe.stubFor(post("/v1/checkout/sessions").willReturn(okJson("""
                {"id": "cs_test_a1", "object": "checkout.session",
                 "url": "https://checkout.stripe.com/c/pay/cs_test_a1"}
                """)));
        Instant before = Instant.now();

        CheckoutPage page = checkout.createPage(41, TWO_BOOKS);

        assertThat(page).isEqualTo(new CheckoutPage("cs_test_a1", "https://checkout.stripe.com/c/pay/cs_test_a1"));
        // What Stripe received: our key, our idempotency key, and the page's content as form fields
        // (Stripe's API takes application/x-www-form-urlencoded, not JSON)
        stripe.verify(postRequestedFor(urlEqualTo("/v1/checkout/sessions"))
                .withHeader("Authorization", equalTo("Bearer sk_test_fake-key"))
                .withHeader("Idempotency-Key", equalTo("checkout-session-order-41"))
                .withFormParam("mode", equalTo("payment"))
                .withFormParam("line_items[0][price_data][product_data][name]", equalTo("Spring in Action"))
                .withFormParam("line_items[0][price_data][unit_amount]", equalTo("4499")) // cents
                .withFormParam("line_items[0][price_data][currency]", equalTo("eur"))
                .withFormParam("line_items[0][quantity]", equalTo("3"))
                .withFormParam("line_items[1][price_data][unit_amount]", equalTo("4250"))
                .withFormParam("line_items[1][quantity]", equalTo("1"))
                .withFormParam("metadata[orderId]", equalTo("41"))
                .withFormParam("success_url", equalTo("http://localhost:4200/orders/41?payment=success"))
                .withFormParam("cancel_url", equalTo("http://localhost:4200/orders/41?payment=cancelled")));
        // The page expires 31 minutes after it was asked for (Unix time, in seconds)
        LoggedRequest request = stripe.findAll(postRequestedFor(urlEqualTo("/v1/checkout/sessions"))).getFirst();
        long expiresAt = Long.parseLong(request.formParameter("expires_at").firstValue());
        assertThat(Instant.ofEpochSecond(expiresAt))
                .isBetween(before.plus(Duration.ofMinutes(31)).minusSeconds(1), Instant.now().plus(Duration.ofMinutes(31)));
    }

    @Test
    void noAnswerFromStripeMeansItIsUnavailable() {
        stripe.stubFor(post("/v1/checkout/sessions").willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> checkout.createPage(41, TWO_BOOKS)).isInstanceOf(StripeUnavailableException.class);
    }

    // Our read timeout (2 s here, 5 s in config-repo) instead of stripe-java's own 80 seconds
    @Test
    void stripeTooSlowMeansItIsUnavailable() {
        stripe.stubFor(post("/v1/checkout/sessions").willReturn(okJson("""
                {"id": "cs_test_late", "object": "checkout.session"}
                """).withFixedDelay(4000)));

        assertThatThrownBy(() -> checkout.createPage(41, TWO_BOOKS)).isInstanceOf(StripeUnavailableException.class);
    }

    @Test
    void stripeFailingItselfMeansItIsUnavailable() {
        stripe.stubFor(post("/v1/checkout/sessions").willReturn(aResponse().withStatus(500).withBody("""
                {"error": {"type": "api_error", "message": "Something went wrong on Stripe's end."}}
                """)));

        assertThatThrownBy(() -> checkout.createPage(41, TWO_BOOKS)).isInstanceOf(StripeUnavailableException.class);
    }

    // Stripe rejecting our key is a wrong setting, not a temporary problem: it is not hidden behind a 503
    @Test
    void stripeRejectingOurKeyIsNotTranslated() {
        stripe.stubFor(post("/v1/checkout/sessions").willReturn(aResponse().withStatus(401).withBody("""
                {"error": {"type": "invalid_request_error", "message": "Invalid API Key provided: sk_test_****-key"}}
                """)));

        assertThatThrownBy(() -> checkout.createPage(41, TWO_BOOKS))
                .isInstanceOf(IllegalStateException.class)
                .hasCauseInstanceOf(AuthenticationException.class);
    }
}
