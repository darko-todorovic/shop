package com.shop.order;

import com.github.tomakehurst.wiremock.client.BasicCredentials;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.json.JsonContent;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.unauthorized;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.shop.order.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Checkout through the whole of order-service as in production: security, controller, CheckoutService, the adapters,
// both HTTP clients with their interceptors (token relay to cart, order's own token to catalog) and a real Postgres.
// No mock of our own code. Only the systems AROUND order are fake: four WireMock servers play cart, catalog, payment
// and Keycloak's token endpoint, answer whatever each test needs (also failures), and record every request they get.
// Kafka is a real one (the test container), and the test reads what order published to it.
// So each test checks: the answer alice gets, what is left in order's database, what each of the other services
// received, and (for a placed order) the event in Kafka
@SpringBootTest(properties = {
        // Short read timeouts, so the "too slow" tests are quick
        "spring.http.serviceclient.cart.read-timeout=500ms",
        "spring.http.serviceclient.catalog.read-timeout=500ms"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CheckoutApiIntegrationTest {

    @RegisterExtension
    static WireMockExtension cart = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension catalog = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension keycloak = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension payment = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    // Plain addresses instead of lb://cart-service and lb://catalog-service: no Eureka in tests
    @DynamicPropertySource
    static void addresses(DynamicPropertyRegistry registry) {
        registry.add("spring.http.serviceclient.cart.base-url", cart::baseUrl);
        registry.add("spring.http.serviceclient.catalog.base-url", catalog::baseUrl);
        registry.add("spring.http.serviceclient.payment.base-url", payment::baseUrl);
        registry.add("spring.security.oauth2.client.provider.keycloak.token-uri", () -> keycloak.baseUrl() + "/token");
    }

    @Autowired
    MockMvcTester mvc;

    @Autowired
    OrderRepository orders;

    @Autowired
    OAuth2AuthorizedClientService authorizedClients;

    // The circuit breakers (step 10.4) count calls across tests: each test starts with both closed and empty
    @Autowired
    @Qualifier("catalogCircuitBreaker")
    CircuitBreaker catalogCircuitBreaker;

    @Autowired
    @Qualifier("paymentCircuitBreaker")
    CircuitBreaker paymentCircuitBreaker;

    // Spring Boot's factory for Kafka consumers (key and value as plain text): the test reads orders.placed with it
    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @BeforeEach
    void setUp() {
        orders.deleteAll();
        catalogCircuitBreaker.reset();
        paymentCircuitBreaker.reset();
        // No stored token from an earlier test: every test sees order fetch its own
        authorizedClients.removeAuthorizedClient("order-service", "order-service");
        keycloak.stubFor(post("/token").willReturn(okJson("""
                {"access_token": "order-service-token", "token_type": "Bearer", "expires_in": 300}
                """)));
        catalog.stubFor(post("/internal/stock-reservations").willReturn(ok()));
        payment.stubFor(post("/internal/checkout-sessions").willReturn(okJson("""
                {"orderId": 0, "sessionId": "cs_test_api",
                 "checkoutUrl": "https://checkout.stripe.com/c/pay/cs_test_api"}
                """)));
    }

    @Test
    void aSuccessfulCheckoutTalksToEveryServiceTheRightWay() {
        cartContains("""
                [{"productId": 5, "name": "Spring in Action", "unitPrice": 44.99, "quantity": 3, "lineTotal": 134.97},
                 {"productId": 6, "name": "Kafka: The Definitive Guide", "unitPrice": 42.50, "quantity": 1,
                  "lineTotal": 42.50}]
                """);

        MvcTestResult result = checkout();

        // alice: 201, her order with the names and prices copied from the cart, and where to pay for it
        assertThat(result)
                .hasStatus(HttpStatus.CREATED)
                .bodyJson().isLenientlyEqualTo("""
                        {"status": "PENDING_PAYMENT", "total": 177.47,
                         "items": [
                           {"productId": 5, "name": "Spring in Action", "unitPrice": 44.99, "quantity": 3},
                           {"productId": 6, "name": "Kafka: The Definitive Guide", "unitPrice": 42.50, "quantity": 1}
                         ],
                         "checkoutUrl": "https://checkout.stripe.com/c/pay/cs_test_api"}
                        """);
        // order's database: one order, placed, with alice's email address from her token
        Order placed = theOnlyOrder();
        assertThat(placed.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(placed.getCustomerEmail()).isEqualTo("alice@example.com");

        // cart: asked with ALICE's token (relay)
        cart.verify(getRequestedFor(urlEqualTo("/cart"))
                .withHeader("Authorization", equalTo("Bearer alices-token")));
        // Keycloak: order asked for a token of its OWN (client credentials, id and secret)
        keycloak.verify(postRequestedFor(urlEqualTo("/token"))
                .withBasicAuth(new BasicCredentials("order-service", "order-service-dev-secret"))
                .withRequestBody(containing("grant_type=client_credentials")));
        // catalog: asked with ORDER's token, never alice's, for the new order's id and the cart's quantities
        catalog.verify(postRequestedFor(urlEqualTo("/internal/stock-reservations"))
                .withHeader("Authorization", equalTo("Bearer order-service-token"))
                .withRequestBody(equalToJson("""
                        {"orderId": %d, "items": [{"productId": 5, "quantity": 3}, {"productId": 6, "quantity": 1}]}
                        """.formatted(placed.getId()))));
        // payment: asked with ORDER's token too, for the new order's page, with the lines alice sees on Stripe's page
        payment.verify(postRequestedFor(urlEqualTo("/internal/checkout-sessions"))
                .withHeader("Authorization", equalTo("Bearer order-service-token"))
                .withRequestBody(equalToJson("""
                        {"orderId": %d,
                         "items": [{"name": "Spring in Action", "unitPrice": 44.99, "quantity": 3},
                                   {"name": "Kafka: The Definitive Guide", "unitPrice": 42.50, "quantity": 1}]}
                        """.formatted(placed.getId()))));
        assertThat(placed.getPaymentSessionId()).isEqualTo("cs_test_api");

        // Kafka: one OrderPlaced in orders.placed, with the order's id as the key, and the JSON that cart reads.
        // eventId and occurredAt are new in every run, so they are only checked to be there
        ConsumerRecord<String, String> event = publishedOrderPlaced(placed.getId());
        assertThat(new JsonContent(event.value())).isLenientlyEqualTo("""
                {"orderId": %d, "customerId": "alice-id",
                 "items": [{"productId": 5, "quantity": 3}, {"productId": 6, "quantity": 1}]}
                """.formatted(placed.getId()));
        assertThat(new JsonContent(event.value())).extractingPath("$.eventId").isNotNull();
        assertThat(new JsonContent(event.value())).extractingPath("$.occurredAt").isNotNull();
        // No Java class name in the headers: other services have their own classes
        assertThat(event.headers().lastHeader("__TypeId__")).isNull();
    }

    // Behind the gateway (step 11.1): the gateway tells order where the request really went (X-Forwarded-*), and the
    // new order's Location points there (http://localhost:8080/api/orders/42), not to order's own address
    @Test
    void behindTheGatewayTheLocationPointsToTheGateway() {
        cartContains("""
                [{"productId": 25, "name": "Chess Set", "unitPrice": 59.00, "quantity": 1, "lineTotal": 59.00}]
                """);

        MvcTestResult result = mvc.post().uri("/orders").with(alice())
                .header("Idempotency-Key", UUID.randomUUID())
                .header("X-Forwarded-Proto", "http")
                .header("X-Forwarded-Host", "localhost:8080")
                .header("X-Forwarded-Prefix", "/api")
                .exchange();

        assertThat(result).hasStatus(HttpStatus.CREATED);
        assertThat(result.getResponse().getHeader("Location"))
                .isEqualTo("http://localhost:8080/api/orders/" + theOnlyOrder().getId());
    }

    @Test
    void anEmptyCartReachesNeitherKeycloakNorCatalog() {
        cartContains("[]");

        assertThat(checkout())
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.detail").isEqualTo("Your cart is empty");

        assertThat(orders.count()).isZero();
        keycloak.verify(0, postRequestedFor(urlEqualTo("/token")));
        catalog.verify(0, postRequestedFor(urlEqualTo("/internal/stock-reservations")));
    }

    // catalog's real 409 (a ProblemDetail with the shortages): alice gets them, and no order is left behind
    @Test
    void notEnoughStockLeavesNoOrderBehind() {
        cartContains("""
                [{"productId": 25, "name": "Chess Set", "unitPrice": 59.00, "quantity": 2, "lineTotal": 118.00}]
                """);
        catalog.stubFor(post("/internal/stock-reservations").willReturn(aResponse()
                .withStatus(409)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("""
                        {"title": "Conflict", "status": 409, "detail": "Not enough stock for order 1",
                         "shortages": [{"productId": 25, "requested": 2, "available": 1}]}
                        """)));

        assertThat(checkout())
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson().isLenientlyEqualTo("""
                        {"detail": "Some products are not available in the requested quantity",
                         "shortages": [{"productId": 25, "requested": 2, "available": 1}]}
                        """);

        assertThat(orders.count()).isZero();
    }

    // The case the draft exists for. catalog RECEIVED the request (WireMock recorded it) but answered too late:
    // it may well have reserved the stock. So the draft stays, for the clean-up (step 9.3); alice does not see it
    @Test
    void catalogTooSlowKeepsTheDraftBecauseTheOutcomeIsUnknown() {
        cartContains("""
                [{"productId": 25, "name": "Chess Set", "unitPrice": 59.00, "quantity": 1, "lineTotal": 59.00}]
                """);
        catalog.stubFor(post("/internal/stock-reservations").willReturn(ok().withFixedDelay(2000)));

        assertThat(checkout())
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("Checkout is temporarily unavailable, please try again later");

        catalog.verify(1, postRequestedFor(urlEqualTo("/internal/stock-reservations")));
        assertThat(theOnlyOrder().getStatus()).isEqualTo(OrderStatus.NEW);
        assertThat(mvc.get().uri("/orders").with(alice()))
                .bodyJson().extractingPath("$.content").asArray().isEmpty();
    }

    // The connection breaks without any answer: the same unknown outcome, the same 503 and the same draft
    @Test
    void catalogDroppingTheConnectionKeepsTheDraft() {
        cartContains("""
                [{"productId": 25, "name": "Chess Set", "unitPrice": 59.00, "quantity": 1, "lineTotal": 59.00}]
                """);
        catalog.stubFor(post("/internal/stock-reservations")
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThat(checkout()).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);

        assertThat(theOnlyOrder().getStatus()).isEqualTo(OrderStatus.NEW);
    }

    // payment's own 503 (Stripe is down): the stock is already reserved, so the draft stays NEW for the clean-up
    // (step 9.3), like when catalog does not answer. alice gets 503 and no event is published
    // catalog fails once, quickly (a 503), and works the next time: the retry (step 10.4) makes the checkout work, and
    // alice never notices. Retrying is safe: catalog reserves once per order
    @Test
    void catalogFailingOnceIsRetriedAndTheCheckoutWorks() {
        cartContains("""
                [{"productId": 25, "name": "Chess Set", "unitPrice": 59.00, "quantity": 1, "lineTotal": 59.00}]
                """);
        catalog.stubFor(post("/internal/stock-reservations").inScenario("catalog hiccup")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503))
                .willSetStateTo("recovered"));
        catalog.stubFor(post("/internal/stock-reservations").inScenario("catalog hiccup")
                .whenScenarioStateIs("recovered")
                .willReturn(ok()));

        assertThat(checkout()).hasStatus(HttpStatus.CREATED);

        catalog.verify(2, postRequestedFor(urlEqualTo("/internal/stock-reservations")));
        assertThat(theOnlyOrder().getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    // payment keeps failing. The first checkout tries 3 times, the second gets 2 tries in: after 5 failed calls the
    // circuit breaker OPENS. From then on order does not even ask payment: the third checkout is a 503 at once, and
    // payment sees no request at all. payment gets time to recover, alice a quick answer
    @Test
    void whenPaymentKeepsFailingTheCircuitOpensAndOrderStopsAsking() {
        cartContains("""
                [{"productId": 25, "name": "Chess Set", "unitPrice": 59.00, "quantity": 1, "lineTotal": 59.00}]
                """);
        payment.stubFor(post("/internal/checkout-sessions").willReturn(aResponse().withStatus(503)));

        assertThat(checkout()).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(checkout()).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);

        payment.verify(5, postRequestedFor(urlEqualTo("/internal/checkout-sessions")));
        assertThat(paymentCircuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        assertThat(checkout())
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("Checkout is temporarily unavailable, please try again later");
        payment.verify(5, postRequestedFor(urlEqualTo("/internal/checkout-sessions")));
        // Each circuit is on its own: catalog was asked every time, its circuit stays closed
        assertThat(catalogCircuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void paymentUnavailableKeepsTheDraft() {
        cartContains("""
                [{"productId": 25, "name": "Chess Set", "unitPrice": 59.00, "quantity": 1, "lineTotal": 59.00}]
                """);
        payment.stubFor(post("/internal/checkout-sessions").willReturn(aResponse().withStatus(503)));

        assertThat(checkout())
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("Checkout is temporarily unavailable, please try again later");

        catalog.verify(1, postRequestedFor(urlEqualTo("/internal/stock-reservations")));
        // A 503 fails fast, so it was tried 3 times (step 10.4) before order gave up
        payment.verify(3, postRequestedFor(urlEqualTo("/internal/checkout-sessions")));
        assertThat(theOnlyOrder().getStatus()).isEqualTo(OrderStatus.NEW);
    }

    // The very first step fails: nothing saved, and nobody else is asked
    @Test
    void cartFailingStopsCheckoutBeforeAnythingHappens() {
        cart.stubFor(get("/cart").willReturn(serverError()));

        assertThat(checkout()).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);

        assertThat(orders.count()).isZero();
        keycloak.verify(0, postRequestedFor(urlEqualTo("/token")));
        catalog.verify(0, postRequestedFor(urlEqualTo("/internal/stock-reservations")));
    }

    // cart refusing the token that order itself accepted a moment ago: a bug (or a token that expired in those
    // milliseconds), not a temporary problem. 500, and still nothing saved
    @Test
    void cartRejectingTheRelayedTokenIsABug() {
        cart.stubFor(get("/cart").willReturn(unauthorized()));

        assertThat(checkout())
                .hasStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                .bodyJson().extractingPath("$.detail").isEqualTo("Something went wrong on our side");

        assertThat(orders.count()).isZero();
        catalog.verify(0, postRequestedFor(urlEqualTo("/internal/stock-reservations")));
    }

    // What cart's GET /cart answers, with ALL of cart's fields (order reads only the lines)
    private static void cartContains(String itemsJson) {
        cart.stubFor(get("/cart").willReturn(okJson("""
                {"customerId": "alice-id", "items": %s, "total": 0.00}
                """.formatted(itemsJson))));
    }

    // alice's mock JWT, with a token text of our choice, so the test can see it arrive at cart
    private static JwtRequestPostProcessor alice() {
        return user("alice-id", "customer", "alices-token");
    }

    // A new checkout attempt, with a new key from alice's client
    private MvcTestResult checkout() {
        return mvc.post().uri("/orders").with(alice()).header("Idempotency-Key", UUID.randomUUID()).exchange();
    }

    // The OrderPlaced event of this order, read from orders.placed. The outbox relay sends it a moment AFTER checkout
    // has committed it (step 10.1), so it may not be in Kafka yet: Awaitility polls again and again until it is
    // there (or fails after 10 seconds). The topic also holds the events of earlier tests, so this one is picked by
    // its key. A new consumer group with "earliest" reads the topic from its start; Kafka's default, "latest",
    // would start AFTER the message that is already there and never see it
    private ConsumerRecord<String, String> publishedOrderPlaced(long orderId) {
        Properties fromTheStart = new Properties();
        fromTheStart.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> consumer =
                     consumerFactory.createConsumer("test-" + UUID.randomUUID(), null, null, fromTheStart)) {
            consumer.subscribe(List.of("orders.placed"));
            List<ConsumerRecord<String, String>> read = new ArrayList<>();
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(read::add);
                assertThat(read).filteredOn(record -> record.key().equals(Long.toString(orderId))).hasSize(1);
            });
            return read.stream().filter(record -> record.key().equals(Long.toString(orderId))).findFirst().orElseThrow();
        }
    }

    private Order theOnlyOrder() {
        List<Order> all = orders.findAll();
        assertThat(all).hasSize(1);
        return all.getFirst();
    }
}
