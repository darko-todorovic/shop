package com.shop.payment;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.shop.payment.stripe.StripeCheckout;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.shop.payment.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;

// POST /internal/checkout-sessions through the whole of payment-service as in production: security, validation,
// controller, service, the real Stripe adapter and a real Postgres. Only Stripe's API is fake (WireMock).
// Each test checks the answer order-service gets, what is left in payment's database, and what Stripe received.
// Every test uses its own order ids and Stripe session ids (both columns are UNIQUE), so nothing needs cleaning up
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CheckoutSessionApiIntegrationTest {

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

    private static final AtomicLong NEXT_ORDER_ID = new AtomicLong(500);

    @Autowired
    MockMvcTester mvc;

    @Autowired
    PaymentRepository payments;

    // The REAL Stripe adapter, wrapped by Mockito: it behaves normally, unless a test changes one method
    @MockitoSpyBean
    StripeCheckout stripeCheckout;

    @Test
    void opensAPaymentPageForAnOrder() {
        long orderId = NEXT_ORDER_ID.getAndIncrement();
        stripeCreatesPage("cs_test_" + orderId);

        assertThat(open(twoBooks(orderId)))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"orderId": %d, "sessionId": "cs_test_%d",
                         "checkoutUrl": "https://checkout.stripe.com/c/pay/cs_test_%d"}
                        """.formatted(orderId, orderId, orderId));

        // payment's database: one payment, waiting for the customer, for 3 x 44.99 + 42.50 = 177.47 euros
        Payment payment = payments.findByOrderId(orderId).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.getAmount()).isEqualTo(new BigDecimal("177.47"));
        assertThat(payment.getCurrency()).isEqualTo("EUR");
        // Stripe: asked once, for this order
        stripe.verify(1, postRequestedFor(urlEqualTo("/v1/checkout/sessions"))
                .withHeader("Idempotency-Key", equalTo("checkout-session-order-" + orderId)));
    }

    // order asks again for the same order (its first answer got lost): the same page, and Stripe is not even asked
    @Test
    void theSameOrderAgainGetsTheSamePage() throws Exception {
        long orderId = NEXT_ORDER_ID.getAndIncrement();
        stripeCreatesPage("cs_test_" + orderId);

        String first = open(twoBooks(orderId)).getResponse().getContentAsString();
        String second = open(twoBooks(orderId)).getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        stripe.verify(1, postRequestedFor(urlEqualTo("/v1/checkout/sessions"))
                .withHeader("Idempotency-Key", equalTo("checkout-session-order-" + orderId)));
    }

    // Two requests for the same order at the very same moment: both find no payment, and the barrier makes both reach
    // Stripe before either saves (every time, not by luck). Both ask with the same idempotency key, so the real Stripe
    // gives both the same page; the unique order_id lets one INSERT through. Both get that page, no 500
    @Test
    void twoRequestsForTheSameOrderAtOnceGetOnePage() throws Exception {
        long orderId = NEXT_ORDER_ID.getAndIncrement();
        stripeCreatesPage("cs_test_" + orderId);
        CyclicBarrier bothAtStripe = new CyclicBarrier(2);
        doAnswer(invocation -> {
            bothAtStripe.await(5, TimeUnit.SECONDS);
            return invocation.callRealMethod();
        }).when(stripeCheckout).createPage(anyLong(), anyList());

        CompletableFuture<MvcTestResult> first = CompletableFuture.supplyAsync(() -> open(twoBooks(orderId)));
        CompletableFuture<MvcTestResult> second = CompletableFuture.supplyAsync(() -> open(twoBooks(orderId)));

        assertThat(List.of(first.join(), second.join()))
                .extracting(result -> result.getResponse().getStatus())
                .containsExactly(200, 200);
        assertThat(first.join().getResponse().getContentAsString())
                .isEqualTo(second.join().getResponse().getContentAsString());
        assertThat(payments.findByOrderId(orderId)).isPresent();
        stripe.verify(2, postRequestedFor(urlEqualTo("/v1/checkout/sessions"))
                .withHeader("Idempotency-Key", equalTo("checkout-session-order-" + orderId)));
    }

    // Stripe too slow: 503 for order, which may try again; nothing was saved
    @Test
    void stripeUnavailableIsA503AndSavesNothing() {
        long orderId = NEXT_ORDER_ID.getAndIncrement();
        stripe.stubFor(post("/v1/checkout/sessions").willReturn(okJson("{}").withFixedDelay(4000)));

        assertThat(open(twoBooks(orderId)))
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("Payment is temporarily unavailable, please try again later");

        assertThat(payments.findByOrderId(orderId)).isEmpty();
    }

    // Checked before anything else happens: Stripe is not asked at all
    @Test
    void anInvalidRequestIsA400WithEveryInvalidField() {
        assertThat(open("""
                {"items": [{"name": "", "unitPrice": 44.999, "quantity": 0}]}
                """))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[*].field").asArray()
                .containsExactly("items[0].name", "items[0].quantity", "items[0].unitPrice", "orderId");
        assertThat(open("""
                {"orderId": 1, "items": []}
                """))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("items");

        stripe.verify(0, postRequestedFor(urlEqualTo("/v1/checkout/sessions")));
    }

    // Only order-service's own token (role "service"): never a customer's, not even an admin's
    @Test
    void onlyAServiceMayOpenPaymentPages() {
        String body = twoBooks(NEXT_ORDER_ID.getAndIncrement());

        assertThat(mvc.post().uri("/internal/checkout-sessions").contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.post().uri("/internal/checkout-sessions").with(user("alice-id", "customer"))
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.post().uri("/internal/checkout-sessions").with(user("bob-id", "admin"))
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    // Stripe's answer to "create a Checkout Session": only the fields we read
    private static void stripeCreatesPage(String sessionId) {
        stripe.stubFor(post("/v1/checkout/sessions")
                .withHeader("Idempotency-Key", equalTo("checkout-session-order-" + sessionId.substring("cs_test_".length())))
                .willReturn(okJson("""
                        {"id": "%s", "object": "checkout.session", "url": "https://checkout.stripe.com/c/pay/%s"}
                        """.formatted(sessionId, sessionId))));
    }

    // What order-service sends for an order of 3 x Spring in Action and 1 x Kafka: The Definitive Guide
    private static String twoBooks(long orderId) {
        return """
                {"orderId": %d,
                 "items": [{"name": "Spring in Action", "unitPrice": 44.99, "quantity": 3},
                           {"name": "Kafka: The Definitive Guide", "unitPrice": 42.50, "quantity": 1}]}
                """.formatted(orderId);
    }

    // As order-service: its own token carries the role "service"
    private MvcTestResult open(String body) {
        return mvc.post().uri("/internal/checkout-sessions").with(user("order-service", "service"))
                .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }
}
