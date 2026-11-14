package com.shop.gateway;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

// The gateway with its real routes, in front of three WireMock servers that play catalog, cart and order. Each test
// sends a request to the gateway (MockMvc) and checks what arrived at the "service": which path, which method, which
// headers and body. No Eureka: "simple discovery" tells the load balancer that catalog-service runs at WireMock's
// address. No Keycloak either: the token decoder is a mock that knows one valid token (TestTokens)
@SpringBootTest
@AutoConfigureMockMvc
class GatewayRoutesIntegrationTest {

    @RegisterExtension
    static WireMockExtension catalog = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension cart = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension order = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    // Where lb://catalog-service etc. lead in this test: one instance each, at its WireMock server
    @DynamicPropertySource
    static void servicesAreWireMock(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.discovery.client.simple.instances.catalog-service[0].uri", catalog::baseUrl);
        registry.add("spring.cloud.discovery.client.simple.instances.cart-service[0].uri", cart::baseUrl);
        registry.add("spring.cloud.discovery.client.simple.instances.order-service[0].uri", order::baseUrl);
    }

    @Autowired
    MockMvcTester mvc;

    // Replaces the decoder Spring Boot builds from Keycloak's address (step 11.2)
    @MockitoBean
    JwtDecoder jwtDecoder;

    @BeforeEach
    void tokens() {
        TestTokens.decodeWith(jwtDecoder);
    }

    // /api is taken off, the rest of the path and the query stay, and the answer comes back unchanged
    @Test
    void productsGoToCatalogWithoutTheApiPrefix() {
        catalog.stubFor(get("/products/1").willReturn(okJson("""
                {"id": 1, "name": "Clean Code", "price": 39.90}
                """)));
        catalog.stubFor(get("/products?page=0&size=5").willReturn(okJson("{\"content\": []}")));
        catalog.stubFor(get("/categories").willReturn(okJson("[]")));

        assertThat(mvc.get().uri("/api/products/1"))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"id": 1, "name": "Clean Code", "price": 39.90}
                        """);
        assertThat(mvc.get().uri("/api/products?page=0&size=5")).hasStatusOk();
        assertThat(mvc.get().uri("/api/categories")).hasStatusOk();

        catalog.verify(getRequestedFor(urlEqualTo("/products/1")));
        catalog.verify(getRequestedFor(urlEqualTo("/products?page=0&size=5")));
        catalog.verify(getRequestedFor(urlEqualTo("/categories")));
    }

    // The customer's token goes through as it came: cart checks it itself
    @Test
    void theCartGetsTheRequestWithItsTokenAndBody() {
        cart.stubFor(put("/cart/items/1").willReturn(okJson("{\"items\": []}")));

        assertThat(mvc.put().uri("/api/cart/items/1")
                .header("Authorization", TestTokens.ALICE)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\": 2}"))
                .hasStatusOk();

        cart.verify(putRequestedFor(urlEqualTo("/cart/items/1"))
                .withHeader("Authorization", equalTo(TestTokens.ALICE))
                .withRequestBody(equalToJson("{\"quantity\": 2}")));
    }

    // Checkout: method, the Idempotency-Key header, and the service's 201 with its Location pass through. order also
    // learns where the request really went (X-Forwarded-*, config-repo/gateway-dev.properties), so the links it builds
    // point to the gateway
    @Test
    void checkoutGoesToOrder() {
        order.stubFor(post("/orders").willReturn(aResponse().withStatus(201)
                .withHeader("Location", "/orders/42")
                .withHeader("Content-Type", "application/json")
                .withBody("{\"id\": 42, \"status\": \"PENDING_PAYMENT\"}")));

        assertThat(mvc.post().uri("http://localhost:8080/api/orders")
                .header("Authorization", TestTokens.ALICE)
                .header("Idempotency-Key", "7f3c2a90-5b1e-4c7d-9a2f-000000000001"))
                .hasStatus(HttpStatus.CREATED)
                .hasHeader("Location", "/orders/42")
                .bodyJson().extractingPath("$.status").isEqualTo("PENDING_PAYMENT");

        order.verify(postRequestedFor(urlEqualTo("/orders"))
                .withHeader("Idempotency-Key", equalTo("7f3c2a90-5b1e-4c7d-9a2f-000000000001"))
                .withHeader("X-Forwarded-Host", equalTo("localhost:8080"))
                .withHeader("X-Forwarded-Prefix", equalTo("/api"))
                .withHeader("X-Forwarded-Proto", equalTo("http")));
    }

    // The service's own errors are passed on as they are: the gateway does not change what the client is told
    @Test
    void aServicesErrorComesBackUnchanged() {
        catalog.stubFor(get("/products/999").willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"status\": 404, \"detail\": \"Product 999 not found\"}")));

        assertThat(mvc.get().uri("/api/products/999"))
                .hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.detail").isEqualTo("Product 999 not found");
    }

    // /internal/** is for the services among themselves, and cannot be reached from outside, even with a valid token.
    // Outside /api it is refused by the security rules (step 11.2: 401 without a token, 403 with one); under /api no
    // route leads there (404). Either way catalog and order never see the request
    @Test
    void internalEndpointsCannotBeReachedFromOutside() {
        assertThat(mvc.post().uri("/internal/stock-reservations")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.post().uri("/internal/stock-reservations").header("Authorization", TestTokens.ALICE))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.post().uri("/api/internal/stock-reservations").header("Authorization", TestTokens.ALICE))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.post().uri("/api/internal/checkout-sessions").header("Authorization", TestTokens.ALICE))
                .hasStatus(HttpStatus.NOT_FOUND);

        catalog.verify(0, anyRequestedFor(anyUrl()));
        order.verify(0, anyRequestedFor(anyUrl()));
    }

    // Swagger UI (step 11.3): the page and its settings come from the gateway itself, without a token. Its list names
    // the three services' descriptions, and each one is fetched through a route from the service's /v3/api-docs
    @Test
    void oneSwaggerUiShowsTheApiOfEveryService() {
        catalog.stubFor(get("/v3/api-docs").willReturn(okJson("{\"openapi\": \"3.1.0\", \"info\": {\"title\": \"Catalog API\"}}")));

        assertThat(mvc.get().uri("/swagger-ui/index.html")).hasStatusOk();
        assertThat(mvc.get().uri("/v3/api-docs/swagger-config"))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"urls": [{"name": "catalog", "url": "/api/docs/catalog"},
                                  {"name": "cart", "url": "/api/docs/cart"},
                                  {"name": "order", "url": "/api/docs/order"}]}
                        """);
        assertThat(mvc.get().uri("/api/docs/catalog"))
                .hasStatusOk()
                .bodyJson().extractingPath("$.info.title").isEqualTo("Catalog API");

        catalog.verify(getRequestedFor(urlEqualTo("/v3/api-docs")));
    }

    @Test
    void aPathNoRouteKnowsIsA404() {
        assertThat(mvc.get().uri("/api/payments").header("Authorization", TestTokens.ALICE))
                .hasStatus(HttpStatus.NOT_FOUND);
    }
}
