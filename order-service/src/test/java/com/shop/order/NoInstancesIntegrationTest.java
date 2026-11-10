package com.shop.order;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.shop.order.catalog.CatalogUnavailableException;
import com.shop.order.catalog.StockReservationRequest;
import com.shop.order.catalog.StockReservations;
import com.shop.order.payment.CheckoutSessionRequest;
import com.shop.order.payment.PaymentPages;
import com.shop.order.payment.PaymentUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.shop.order.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// A service order needs has NO running instance at all: it was stopped cleanly and signed out of Eureka. The
// addresses stay lb://cart-service, lb://catalog-service and lb://payment-service, as in production; tests have no
// Eureka, so Spring Cloud LoadBalancer finds no instance of any of them, exactly that situation. It throws before
// any HTTP request is made, and that must be the same "temporarily unavailable" as a service that does not answer:
// 503, not 500
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NoInstancesIntegrationTest {

    // Keycloak's token endpoint, for order-service's own token to catalog and payment: never the real Keycloak
    @RegisterExtension
    static WireMockExtension keycloak = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @DynamicPropertySource
    static void keycloakIsWireMock(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.client.provider.keycloak.token-uri", () -> keycloak.baseUrl() + "/token");
    }

    @Autowired
    MockMvcTester mvc;

    @Autowired
    OrderRepository orders;

    @Autowired
    StockReservations stockReservations;

    @Autowired
    PaymentPages paymentPages;

    // order-service's own token, for catalog and payment
    @BeforeEach
    void keycloakIssuesTokens() {
        keycloak.stubFor(post("/token").willReturn(okJson("""
                {"access_token": "order-service-token", "token_type": "Bearer", "expires_in": 300}
                """)));
    }

    // What alice got in step 7.3 when cart was stopped: "Something went wrong on our side" (500)
    @Test
    void checkoutWithoutARunningCartIsA503() {
        long ordersBefore = orders.count();

        assertThat(mvc.post().uri("/orders").with(user("alice-id", "customer"))
                .header("Idempotency-Key", UUID.randomUUID()))
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("Checkout is temporarily unavailable, please try again later");

        assertThat(orders.count()).isEqualTo(ordersBefore);
    }

    @Test
    void reservingStockWithoutARunningCatalogMeansCatalogIsUnavailable() {
        assertThatThrownBy(() -> stockReservations.reserve(41, List.of(new StockReservationRequest.Item(5L, 1))))
                .isInstanceOf(CatalogUnavailableException.class);
    }

    @Test
    void aPaymentPageWithoutARunningPaymentMeansPaymentIsUnavailable() {
        assertThatThrownBy(() -> paymentPages.open(41,
                List.of(new CheckoutSessionRequest.Item("Spring in Action", new BigDecimal("44.99"), 1))))
                .isInstanceOf(PaymentUnavailableException.class);
    }
}
