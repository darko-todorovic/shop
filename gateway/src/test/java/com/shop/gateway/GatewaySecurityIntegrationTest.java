package com.shop.gateway;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

// Who gets through the gateway (step 11.2): the token check at the door, and CORS for the Angular app. WireMock plays
// catalog and cart, so the tests can tell whether a request reached a service at all
@SpringBootTest
@AutoConfigureMockMvc
class GatewaySecurityIntegrationTest {

    private static final String ANGULAR = "http://localhost:4200";

    @RegisterExtension
    static WireMockExtension catalog = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension cart = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @DynamicPropertySource
    static void servicesAreWireMock(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.discovery.client.simple.instances.catalog-service[0].uri", catalog::baseUrl);
        registry.add("spring.cloud.discovery.client.simple.instances.cart-service[0].uri", cart::baseUrl);
    }

    @Autowired
    MockMvcTester mvc;

    @MockitoBean
    JwtDecoder jwtDecoder;

    @BeforeEach
    void tokens() {
        TestTokens.decodeWith(jwtDecoder);
    }

    // ----- The token check -----

    // Reading the catalog is public at the gateway as in catalog itself; changing it is not
    @Test
    void catalogCanBeReadWithoutAToken() {
        catalog.stubFor(get("/products/1").willReturn(okJson("{\"id\": 1}")));

        assertThat(mvc.get().uri("/api/products/1")).hasStatusOk();
        assertThat(mvc.post().uri("/api/products")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.delete().uri("/api/products/1")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // No token: 401 at the gateway, and cart never sees the request
    @Test
    void aRequestWithoutATokenNeverReachesTheService() {
        assertThat(mvc.get().uri("/api/cart"))
                .hasStatus(HttpStatus.UNAUTHORIZED)
                // "send a Bearer token"; Spring Security 7 adds where to find out how to get one (resource_metadata)
                .headers().hasHeaderSatisfying("WWW-Authenticate",
                        values -> assertThat(values.getFirst()).startsWith("Bearer"));

        cart.verify(0, anyRequestedFor(anyUrl()));
    }

    // An expired (or forged) token is refused at the door too: the services only ever see tokens that passed
    @Test
    void anInvalidTokenIsRefusedAtTheGateway() {
        assertThat(mvc.get().uri("/api/cart").header("Authorization", TestTokens.EXPIRED))
                .hasStatus(HttpStatus.UNAUTHORIZED)
                .headers().hasHeaderSatisfying("WWW-Authenticate",
                        values -> assertThat(values).anySatisfy(value -> assertThat(value).contains("invalid_token")));

        cart.verify(0, anyRequestedFor(anyUrl()));
    }

    // The gateway asks "is the token valid?", not "may this user do this?": bob (admin, no customer) gets through to
    // cart, and cart says no. Roles stay the services' business, in one place each
    @Test
    void rolesAreCheckedByTheServices() {
        cart.stubFor(get("/cart").willReturn(aResponse().withStatus(403)));

        assertThat(mvc.get().uri("/api/cart").header("Authorization", TestTokens.BOB)).hasStatus(HttpStatus.FORBIDDEN);

        cart.verify(1, anyRequestedFor(anyUrl()));
    }

    @Test
    void anyoneMayAskWhetherTheGatewayIsRunning() {
        assertThat(mvc.get().uri("/actuator/health")).hasStatusOk();
        assertThat(mvc.post().uri("/actuator/refresh").header("Authorization", TestTokens.ALICE))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    // ----- CORS -----

    // The browser's question before a checkout from the Angular app: "may a page from localhost:4200 POST to
    // /api/orders, with these headers?" The gateway answers itself (no token needed for the question), and order never
    // sees it. Max-Age: the browser may remember the answer for an hour
    @Test
    void theAngularAppMayCallTheApi() {
        assertThat(mvc.options().uri("/api/orders")
                .header("Origin", ANGULAR)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type,idempotency-key"))
                .hasStatusOk()
                .hasHeader("Access-Control-Allow-Origin", ANGULAR)
                .hasHeader("Access-Control-Max-Age", "3600")
                .headers().hasHeaderSatisfying("Access-Control-Allow-Methods",
                        values -> assertThat(String.join(",", values)).contains("POST"))
                .hasHeaderSatisfying("Access-Control-Allow-Headers",
                        values -> assertThat(String.join(",", values).toLowerCase())
                                .contains("authorization", "idempotency-key"));
    }

    // Any other page: the gateway refuses the preflight, and the browser does not send the real request
    @Test
    void anotherWebsiteMayNot() {
        assertThat(mvc.options().uri("/api/orders")
                .header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "POST"))
                .hasStatus(HttpStatus.FORBIDDEN)
                .doesNotContainHeader("Access-Control-Allow-Origin");
    }

    // The real request from the Angular app: the service's answer comes back with the CORS headers the browser needs
    // to hand it to the page, Location included (where a new order lives)
    @Test
    void theAnswerToTheAngularAppCarriesTheCorsHeaders() {
        catalog.stubFor(get("/products/1").willReturn(okJson("{\"id\": 1}")));

        assertThat(mvc.get().uri("/api/products/1").header("Origin", ANGULAR))
                .hasStatusOk()
                .hasHeader("Access-Control-Allow-Origin", ANGULAR)
                .headers().hasHeaderSatisfying("Access-Control-Expose-Headers",
                        values -> assertThat(String.join(",", values)).contains("Location"));
    }
}
