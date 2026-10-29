package com.shop.order.cart;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.shop.order.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.serviceUnavailable;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// CartClient as Spring builds it (the "cart" group's RestClient with the token relay and the timeouts), sending real
// HTTP requests. WireMock plays cart-service and records every request it gets, headers included
@SpringBootTest(properties = "spring.http.serviceclient.cart.read-timeout=500ms") // short: the timeout test is quick
@Import(TestcontainersConfiguration.class)
class CartClientIntegrationTest {

    @RegisterExtension
    static WireMockExtension cart = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    // order must call WireMock instead of lb://cart-service
    @DynamicPropertySource
    static void cartAddress(DynamicPropertyRegistry registry) {
        registry.add("spring.http.serviceclient.cart.base-url", cart::baseUrl);
    }

    @Autowired
    CartClient cartClient;

    @Autowired
    CustomerCart customerCart;

    // The security context belongs to the test's thread: leave it empty for the next test
    @AfterEach
    void logOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void sendsTheCustomersOwnTokenAndReadsTheCart() {
        cart.stubFor(get("/cart").willReturn(okJson("""
                {"customerId": "alice-id",
                 "items": [
                   {"productId": 1, "name": "Clean Code", "unitPrice": 39.90, "quantity": 2, "lineTotal": 79.80},
                   {"productId": 5, "name": "Spring in Action", "unitPrice": 44.99, "quantity": 1, "lineTotal": 44.99}
                 ],
                 "total": 124.79}
                """)));
        loggedInAs("alice-id", "alices-token");

        CartContents contents = cartClient.getCart();

        // customerId, lineTotal and total are in cart's answer but not in our records: ignored
        assertThat(contents.items()).containsExactly(
                new CartLine(1L, "Clean Code", new BigDecimal("39.90"), 2),
                new CartLine(5L, "Spring in Action", new BigDecimal("44.99"), 1));
        // Exactly the token order received, unchanged
        cart.verify(getRequestedFor(urlEqualTo("/cart"))
                .withHeader("Authorization", equalTo("Bearer alices-token")));
    }

    // Like a background thread (a Kafka listener, a scheduled job): no customer request, no token
    @Test
    void withoutACustomerTokenNoRequestIsSent() {
        assertThatThrownBy(() -> cartClient.getCart())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("No customer token to relay");

        cart.verify(0, getRequestedFor(urlEqualTo("/cart")));
    }

    // cart answers 503 itself, for example because its Redis is down
    @Test
    void cartFailingIsUnavailable() {
        cart.stubFor(get("/cart").willReturn(serviceUnavailable()));
        loggedInAs("alice-id", "alices-token");

        assertThatThrownBy(customerCart::getContents).isInstanceOf(CartUnavailableException.class);
    }

    // "cart" answers only after 5 seconds; order's read timeout (500 ms in this test) must cut it off
    @Test
    void slowCartIsCutOffByTheReadTimeout() {
        cart.stubFor(get("/cart").willReturn(okJson("{\"items\": []}").withFixedDelay(5000)));
        loggedInAs("alice-id", "alices-token");

        long start = System.nanoTime();
        assertThatThrownBy(customerCart::getContents)
                .isInstanceOf(CartUnavailableException.class)
                .rootCause().hasMessageContaining("timed out");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }

    // What Spring Security does when order receives a request with a valid token: it stores the checked token in the
    // security context of the thread handling the request. A test has no such request, so it does the same by hand
    private static void loggedInAs(String customerId, String tokenValue) {
        Jwt token = Jwt.withTokenValue(tokenValue).header("alg", "none").subject(customerId).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(token));
    }
}
