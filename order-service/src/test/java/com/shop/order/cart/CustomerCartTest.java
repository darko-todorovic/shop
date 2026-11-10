package com.shop.order.cart;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// A plain unit test, like cart's ProductCatalogTest: the HTTP client is a Mockito mock that throws exactly what the
// real client throws for each kind of answer from cart. The real HTTP calls are in CartClientIntegrationTest
class CustomerCartTest {

    private final CartClient client = mock(CartClient.class);
    private final CustomerCart customerCart = new CustomerCart(client);

    @Test
    void returnsTheCartContents() {
        CartContents contents = new CartContents(List.of(
                new CartLine(1L, "Clean Code", new BigDecimal("39.90"), 2)));
        when(client.getCart()).thenReturn(contents);

        assertThat(customerCart.getContents()).isEqualTo(contents);
    }

    // What RestClient throws when there is no answer at all: connection refused, or a timeout
    @Test
    void noAnswerFromCartMeansItIsUnavailable() {
        when(client.getCart()).thenThrow(new ResourceAccessException("I/O error: Connection refused"));

        assertThatThrownBy(customerCart::getContents).isInstanceOf(CartUnavailableException.class);
    }

    // For example cart's own 503 when its Redis is down
    // Spring Cloud LoadBalancer's answer when no cart instance runs at all (the real message is checked in
    // NoInstancesIntegrationTest)
    @Test
    void noRunningCartMeansItIsUnavailable() {
        when(client.getCart()).thenThrow(new IllegalStateException("No instances available for cart-service"));

        assertThatThrownBy(customerCart::getContents).isInstanceOf(CartUnavailableException.class);
    }

    // Any other IllegalStateException is a bug (here: BearerTokenRelay's, outside a customer's request), not hidden
    @Test
    void anyOtherIllegalStateIsABug() {
        when(client.getCart()).thenThrow(new IllegalStateException("No customer token to relay"));

        assertThatThrownBy(customerCart::getContents)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("No customer token to relay");
    }

    @Test
    void cartFailingItselfMeansItIsUnavailable() {
        when(client.getCart()).thenThrow(HttpServerErrorException.create(
                HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", HttpHeaders.EMPTY, null, null));

        assertThatThrownBy(customerCart::getContents).isInstanceOf(CartUnavailableException.class);
    }

    // cart refusing the relayed token is a bug in order, not a temporary problem: not hidden behind a 503
    @Test
    void cartRejectingTheTokenIsNotTranslated() {
        when(client.getCart()).thenThrow(HttpClientErrorException.create(
                HttpStatus.UNAUTHORIZED, "Unauthorized", HttpHeaders.EMPTY, null, null));

        assertThatThrownBy(customerCart::getContents).isInstanceOf(HttpClientErrorException.Unauthorized.class);
    }
}
