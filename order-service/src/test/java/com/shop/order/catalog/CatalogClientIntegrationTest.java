package com.shop.order.catalog;

import com.github.tomakehurst.wiremock.client.BasicCredentials;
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

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.unauthorized;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// CatalogClient as Spring builds it: the "catalog" group's RestClient with order-service's own token. Two WireMock
// servers play Keycloak's token endpoint and catalog-service, and record every request they get.
// The last tests go through StockReservations: how catalog's real HTTP answers become order's exceptions
@SpringBootTest(properties = "spring.http.serviceclient.catalog.read-timeout=500ms") // short: the timeout test is quick
@Import(TestcontainersConfiguration.class)
class CatalogClientIntegrationTest {

    @RegisterExtension
    static WireMockExtension keycloak = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @RegisterExtension
    static WireMockExtension catalog = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    // order must ask WireMock for its tokens instead of Keycloak, and call WireMock instead of lb://catalog-service
    @DynamicPropertySource
    static void addresses(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.client.provider.keycloak.token-uri", () -> keycloak.baseUrl() + "/token");
        registry.add("spring.http.serviceclient.catalog.base-url", catalog::baseUrl);
    }

    @Autowired
    CatalogClient catalogClient;

    @Autowired
    StockReservations stockReservations;

    @Autowired
    @Qualifier("catalogCircuitBreaker")
    CircuitBreaker catalogCircuitBreaker;

    // Where order keeps the tokens it got (one per name)
    @Autowired
    OAuth2AuthorizedClientService authorizedClients;

    @BeforeEach
    void setUp() {
        // The store lives as long as the Spring context, which later tests reuse: every test starts without a token
        authorizedClients.removeAuthorizedClient("order-service", "order-service");
        // and the circuit breaker (step 10.4) closed, without the failures of earlier tests
        catalogCircuitBreaker.reset();
        keycloakIssues("token-1", 300);
        catalog.stubFor(post("/internal/stock-reservations").willReturn(ok()));
    }

    @AfterEach
    void logOut() {
        SecurityContextHolder.clearContext();
    }

    // During alice's checkout: catalog must get order-service's token, not alice's
    @Test
    void catalogGetsOrderServicesOwnTokenNotTheCustomers() {
        loggedInAs("alice-id", "alices-token");

        catalogClient.reserveStock(new StockReservationRequest(17L,
                List.of(new StockReservationRequest.Item(25L, 1))));

        // order asked Keycloak for a token of its own: client credentials, its id and secret as HTTP Basic
        keycloak.verify(postRequestedFor(urlEqualTo("/token"))
                .withBasicAuth(new BasicCredentials("order-service", "order-service-dev-secret"))
                .withRequestBody(containing("grant_type=client_credentials")));
        // ...and sent THAT token to catalog
        catalog.verify(postRequestedFor(urlEqualTo("/internal/stock-reservations"))
                .withHeader("Authorization", equalTo("Bearer token-1"))
                .withRequestBody(equalToJson("""
                        {"orderId": 17, "items": [{"productId": 25, "quantity": 1}]}
                        """)));
    }

    // alice's checkout, carol's, and one with no user at all (like a background job later): one token for all,
    // fetched once, then taken from the store
    @Test
    void oneTokenIsSharedByAllRequests() {
        loggedInAs("alice-id", "alices-token");
        reserve(17);
        loggedInAs("carol-id", "carols-token");
        reserve(18);
        SecurityContextHolder.clearContext();
        reserve(19);

        keycloak.verify(1, postRequestedFor(urlEqualTo("/token")));
        catalog.verify(3, postRequestedFor(urlEqualTo("/internal/stock-reservations"))
                .withHeader("Authorization", equalTo("Bearer token-1")));
    }

    // A token that expires within 60 seconds is not used any more: it could expire on its way to catalog.
    // With only 30 seconds to live, every request needs a new one
    @Test
    void aTokenAboutToExpireIsReplaced() {
        keycloakIssues("short-lived", 30);

        reserve(17);
        reserve(18);

        keycloak.verify(2, postRequestedFor(urlEqualTo("/token")));
    }

    // catalog stops accepting the token (in real life: Keycloak was recreated and signs with new keys). The stored
    // token is forgotten, so the next request fetches a new one instead of failing until the old one expires
    @Test
    void aRejectedTokenIsForgotten() {
        catalog.stubFor(post("/internal/stock-reservations").willReturn(unauthorized()
                .withHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"")));
        assertThatThrownBy(() -> reserve(17)).isInstanceOf(HttpClientErrorException.Unauthorized.class);

        catalog.stubFor(post("/internal/stock-reservations").willReturn(ok()));
        reserve(18);

        keycloak.verify(2, postRequestedFor(urlEqualTo("/token")));
    }

    // catalog's real 409 for an order it cannot fill: a ProblemDetail with the missing products. order reads the
    // shortages out of it and ignores the rest
    @Test
    void notEnoughStockComesWithTheMissingProducts() {
        catalog.stubFor(post("/internal/stock-reservations").willReturn(aResponse()
                .withStatus(409)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("""
                        {"type": "about:blank", "title": "Conflict", "status": 409,
                         "detail": "Not enough stock for order 17", "instance": "/internal/stock-reservations",
                         "shortages": [{"productId": 25, "requested": 2, "available": 1},
                                       {"productId": 7, "requested": 1, "available": 0}]}
                        """)));

        assertThatThrownBy(() -> stockReservations.reserve(17, List.of(
                new StockReservationRequest.Item(25L, 2), new StockReservationRequest.Item(7L, 1))))
                .isInstanceOfSatisfying(NotEnoughStockException.class, e -> assertThat(e.getShortages())
                        .containsExactly(
                                new NotEnoughStockException.Shortage(25L, 2, 1),
                                new NotEnoughStockException.Shortage(7L, 1, 0)));
        // catalog's clear answer, not a failure: never retried (step 10.4), and not counted by the circuit breaker
        catalog.verify(1, postRequestedFor(urlEqualTo("/internal/stock-reservations")));
        assertThat(catalogCircuitBreaker.getMetrics().getNumberOfFailedCalls()).isZero();
    }

    // catalog's 409 after its retries ran out ("changed by someone else at the same moment"): no shortages in it.
    // Not a stock problem, a temporary one
    @Test
    void aConflictWithoutShortagesIsTemporary() {
        catalog.stubFor(post("/internal/stock-reservations").willReturn(aResponse()
                .withStatus(409)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("""
                        {"title": "Conflict", "status": 409,
                         "detail": "The data was changed by someone else at the same moment, please try again"}
                        """)));

        assertThatThrownBy(() -> stockReservations.reserve(17, List.of(new StockReservationRequest.Item(25L, 1))))
                .isInstanceOf(CatalogUnavailableException.class);
        // Temporary, and fast: tried 3 times in all (step 10.4)
        catalog.verify(3, postRequestedFor(urlEqualTo("/internal/stock-reservations")));
    }

    // "catalog" answers only after 5 seconds; the read timeout (500 ms in this test) cuts it off
    @Test
    void slowCatalogIsCutOffByTheReadTimeout() {
        catalog.stubFor(post("/internal/stock-reservations").willReturn(ok().withFixedDelay(5000)));

        long start = System.nanoTime();
        assertThatThrownBy(() -> stockReservations.reserve(17, List.of(new StockReservationRequest.Item(25L, 1))))
                .isInstanceOf(CatalogUnavailableException.class)
                .rootCause().hasMessageContaining("timed out");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }

    private void reserve(long orderId) {
        catalogClient.reserveStock(new StockReservationRequest(orderId,
                List.of(new StockReservationRequest.Item(25L, 1))));
    }

    // What Keycloak's token endpoint answers to client credentials: a token and how many seconds it lives
    private static void keycloakIssues(String token, int expiresIn) {
        keycloak.stubFor(post("/token").willReturn(okJson("""
                {"access_token": "%s", "token_type": "Bearer", "expires_in": %d}
                """.formatted(token, expiresIn))));
    }

    // What Spring Security does for an incoming customer request (see CartClientIntegrationTest)
    private static void loggedInAs(String customerId, String tokenValue) {
        Jwt token = Jwt.withTokenValue(tokenValue).header("alg", "none").subject(customerId).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(token));
    }
}
