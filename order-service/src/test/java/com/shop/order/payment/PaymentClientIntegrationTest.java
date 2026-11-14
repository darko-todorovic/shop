package com.shop.order.payment;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import com.shop.order.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.HttpClientErrorException;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// PaymentPages with PaymentClient as Spring builds it (the "payment" group with order-service's own token and the
// timeouts), sending real HTTP requests. Two WireMock servers play Keycloak's token endpoint and payment-service.
// The token handling itself (stored, shared, renewed, forgotten) is the same interceptor as catalog's, tested in
// CatalogClientIntegrationTest; here only that payment gets it too
@SpringBootTest(properties = "spring.http.serviceclient.payment.read-timeout=500ms") // short: the timeout test is quick
@Import(TestcontainersConfiguration.class)
class PaymentClientIntegrationTest {

    @RegisterExtension
    static WireMockExtension keycloak = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension payment = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    // order must ask WireMock for its tokens instead of Keycloak, and call WireMock instead of lb://payment-service
    @DynamicPropertySource
    static void addresses(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.client.provider.keycloak.token-uri", () -> keycloak.baseUrl() + "/token");
        registry.add("spring.http.serviceclient.payment.base-url", payment::baseUrl);
    }

    private static final List<CheckoutSessionRequest.Item> TWO_BOOKS = List.of(
            new CheckoutSessionRequest.Item("Spring in Action", new BigDecimal("44.99"), 3),
            new CheckoutSessionRequest.Item("Kafka: The Definitive Guide", new BigDecimal("42.50"), 1));

    @Autowired
    PaymentPages paymentPages;

    @Autowired
    @Qualifier("paymentCircuitBreaker")
    CircuitBreaker paymentCircuitBreaker;

    @Autowired
    OAuth2AuthorizedClientService authorizedClients;

    @BeforeEach
    void setUp() {
        // The store lives as long as the Spring context: every test starts without a token
        authorizedClients.removeAuthorizedClient("order-service", "order-service");
        // and the circuit breaker (step 10.4) closed, without the failures of earlier tests
        paymentCircuitBreaker.reset();
        keycloak.stubFor(post("/token").willReturn(okJson("""
                {"access_token": "order-service-token", "token_type": "Bearer", "expires_in": 300}
                """)));
    }

    @AfterEach
    void logOut() {
        SecurityContextHolder.clearContext();
    }

    // During alice's checkout: payment gets order-service's token, not alice's, and the order's lines as JSON
    @Test
    void asksPaymentForTheOrdersPageWithOrderServicesOwnToken() {
        loggedInAs("alice-id", "alices-token");
        payment.stubFor(post("/internal/checkout-sessions").willReturn(okJson("""
                {"orderId": 41, "sessionId": "cs_test_a1",
                 "checkoutUrl": "https://checkout.stripe.com/c/pay/cs_test_a1"}
                """)));

        CheckoutSession page = paymentPages.open(41, TWO_BOOKS);

        assertThat(page)
                .isEqualTo(new CheckoutSession(41L, "cs_test_a1", "https://checkout.stripe.com/c/pay/cs_test_a1"));
        payment.verify(postRequestedFor(urlEqualTo("/internal/checkout-sessions"))
                .withHeader("Authorization", equalTo("Bearer order-service-token"))
                .withRequestBody(equalToJson("""
                        {"orderId": 41,
                         "items": [{"name": "Spring in Action", "unitPrice": 44.99, "quantity": 3},
                                   {"name": "Kafka: The Definitive Guide", "unitPrice": 42.50, "quantity": 1}]}
                        """)));
    }

    // payment's own 503 (Stripe is not available): passed on as "payment unavailable"
    @Test
    void paymentFailingItselfMeansItIsUnavailable() {
        payment.stubFor(post("/internal/checkout-sessions").willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> paymentPages.open(41, TWO_BOOKS)).isInstanceOf(PaymentUnavailableException.class);
        // A 503 fails fast: tried 3 times in all (step 10.4)
        payment.verify(3, postRequestedFor(urlEqualTo("/internal/checkout-sessions")));
    }

    @Test
    void noAnswerFromPaymentMeansItIsUnavailable() {
        payment.stubFor(post("/internal/checkout-sessions")
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> paymentPages.open(41, TWO_BOOKS)).isInstanceOf(PaymentUnavailableException.class);
    }

    @Test
    void slowPaymentIsCutOffByTheReadTimeout() {
        payment.stubFor(post("/internal/checkout-sessions").willReturn(okJson("{}").withFixedDelay(5000)));

        long start = System.nanoTime();
        assertThatThrownBy(() -> paymentPages.open(41, TWO_BOOKS))
                .isInstanceOf(PaymentUnavailableException.class)
                .rootCause().hasMessageContaining("timed out");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
        // A timeout is NOT retried (step 10.4): payment is slow, more requests would only add to its load
        payment.verify(1, postRequestedFor(urlEqualTo("/internal/checkout-sessions")));
    }

    // payment refusing order-service's own token is a bug in our setup, not a temporary problem: not hidden
    @Test
    void paymentRefusingOurTokenIsNotTranslated() {
        payment.stubFor(post("/internal/checkout-sessions").willReturn(aResponse().withStatus(403)));

        assertThatThrownBy(() -> paymentPages.open(41, TWO_BOOKS))
                .isInstanceOf(HttpClientErrorException.Forbidden.class);
    }

    // What Spring Security does for an incoming customer request (see CatalogClientIntegrationTest)
    private static void loggedInAs(String customerId, String tokenValue) {
        Jwt token = Jwt.withTokenValue(tokenValue).header("alg", "none").subject(customerId).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(token));
    }
}
