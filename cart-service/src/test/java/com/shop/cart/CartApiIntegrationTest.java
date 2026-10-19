package com.shop.cart;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.shop.cart.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

// The whole cart-service as in production: HTTP request -> security -> controller -> service -> a real Redis
// (Testcontainers) and real HTTP calls to catalog. Only catalog itself is fake: WireMock is a small HTTP server that
// answers whatever each test tells it to. So cart is tested on its own, without starting catalog-service, and
// "catalog" can fail or hang on request, which the real one would never do when you need it
@SpringBootTest(properties = "spring.http.serviceclient.catalog.read-timeout=500ms") // short: the timeout test is quick
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CartApiIntegrationTest {

    // Starts WireMock on a free port before the first test and stops it after the last one.
    // It also forgets all stubs (the "when asked X, answer Y" rules) after each test
    @RegisterExtension
    static WireMockExtension catalog = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    // cart must call WireMock instead of catalog. The port is only known once WireMock runs, so the address is set
    // here, before Spring starts, instead of in a properties file. A plain http:// address, not lb://, so no
    // load balancing and no Eureka are involved in the test
    @DynamicPropertySource
    static void catalogAddress(DynamicPropertyRegistry registry) {
        registry.add("spring.http.serviceclient.catalog.base-url", catalog::baseUrl);
    }

    @Autowired
    MockMvcTester mvc;

    @Autowired
    StringRedisTemplate redis;

    @BeforeEach
    void setUp() {
        redis.delete(List.of("cart:alice-id", "cart:carol-id"));
        catalog.stubFor(get("/products/1").willReturn(okJson(product(1, "Clean Code", "39.90"))));
        catalog.stubFor(get("/products/5").willReturn(okJson(product(5, "Spring in Action", "44.99"))));
    }

    @Test
    void cartShowsCurrentNamesPricesAndTotalsFromCatalog() {
        assertThat(putQuantity("alice-id", 1, 2)).hasStatusOk();
        assertThat(putQuantity("alice-id", 5, 1)).hasStatusOk();

        assertThat(mvc.get().uri("/cart").with(user("alice-id", "customer")))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"customerId": "alice-id",
                         "items": [
                           {"productId": 1, "name": "Clean Code",
                            "unitPrice": 39.90, "quantity": 2, "lineTotal": 79.80},
                           {"productId": 5, "name": "Spring in Action",
                            "unitPrice": 44.99, "quantity": 1, "lineTotal": 44.99}
                         ],
                         "total": 124.79}
                        """);

        // WireMock records every request: cart really asked "catalog" over HTTP
        catalog.verify(getRequestedFor(urlEqualTo("/products/1")));
    }

    @Test
    void theCartIsARedisHashThatExpiresAfter7Days() {
        assertThat(putQuantity("alice-id", 1, 2)).hasStatusOk();

        assertThat(redis.<String, String>opsForHash().entries("cart:alice-id")).containsOnly(entry("1", "2"));
        assertThat(redis.getExpire("cart:alice-id"))
                .isBetween(Duration.ofDays(7).minusMinutes(1).toSeconds(), Duration.ofDays(7).toSeconds());
    }

    @Test
    void quantityZeroAndDeleteRemoveProducts() {
        assertThat(putQuantity("alice-id", 1, 2)).hasStatusOk();
        assertThat(putQuantity("alice-id", 5, 1)).hasStatusOk();

        assertThat(putQuantity("alice-id", 1, 0)).hasStatusOk();
        assertThat(mvc.delete().uri("/cart/items/5").with(user("alice-id", "customer")))
                .hasStatus(HttpStatus.NO_CONTENT);

        // The last product is gone, so Redis deleted the whole key by itself
        assertThat(redis.hasKey("cart:alice-id")).isFalse();
    }

    @Test
    void clearingTheCartDeletesIt() {
        assertThat(putQuantity("alice-id", 1, 2)).hasStatusOk();

        assertThat(mvc.delete().uri("/cart").with(user("alice-id", "customer"))).hasStatus(HttpStatus.NO_CONTENT);

        assertThat(redis.hasKey("cart:alice-id")).isFalse();
    }

    @Test
    void everyCustomerHasTheirOwnCart() {
        assertThat(putQuantity("alice-id", 1, 2)).hasStatusOk();

        assertThat(mvc.get().uri("/cart").with(user("carol-id", "customer")))
                .bodyJson().extractingPath("$.items").asArray().isEmpty();
    }

    @Test
    void unknownProductIsA404AndNothingIsStored() {
        catalog.stubFor(get("/products/999").willReturn(notFound()));

        assertThat(putQuantity("alice-id", 999, 1))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.detail").isEqualTo("Product 999 does not exist");

        assertThat(redis.hasKey("cart:alice-id")).isFalse();
    }

    @Test
    void productDeletedFromCatalogDisappearsFromTheCart() {
        assertThat(putQuantity("alice-id", 1, 2)).hasStatusOk();
        assertThat(putQuantity("alice-id", 5, 1)).hasStatusOk();

        // From now on "catalog" no longer knows product 5 (for the same URL, the newest stub wins)
        catalog.stubFor(get("/products/5").willReturn(notFound()));

        assertThat(mvc.get().uri("/cart").with(user("alice-id", "customer")))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"items": [{"productId": 1}], "total": 79.80}
                        """);
        assertThat(redis.<String, String>opsForHash().entries("cart:alice-id")).containsOnly(entry("1", "2"));
    }

    @Test
    void catalogFailingIsA503AndNothingIsStored() {
        catalog.stubFor(get("/products/1").willReturn(serverError()));

        assertThat(putQuantity("alice-id", 1, 2)).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);

        assertThat(redis.hasKey("cart:alice-id")).isFalse();
    }

    // "catalog" answers only after 5 seconds; cart's read timeout (500 ms in this test) must cut it off
    @Test
    void slowCatalogIsCutOffByTheReadTimeout() {
        catalog.stubFor(get("/products/1")
                .willReturn(okJson(product(1, "Clean Code", "39.90")).withFixedDelay(5000)));

        long start = System.nanoTime();
        assertThat(putQuantity("alice-id", 1, 2)).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }

    private MvcTestResult putQuantity(String customerId, long productId, int quantity) {
        return mvc.put().uri("/cart/items/{productId}", productId)
                .with(user(customerId, "customer"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\": %d}".formatted(quantity))
                .exchange();
    }

    // What catalog's GET /products/{id} answers, with ALL of catalog's fields on purpose: cart's CatalogProduct
    // has only id, name and price, and must ignore the rest
    private static String product(long id, String name, String price) {
        return """
                {"id": %d, "name": "%s", "description": "A book", "price": %s, "stock": 10,
                 "category": {"id": 1, "name": "Books"}, "createdAt": "2026-01-01T10:00:00Z"}
                """.formatted(id, name, price);
    }
}
