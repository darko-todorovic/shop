package com.shop.cart.catalog;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// A plain unit test: the HTTP client is a Mockito mock that throws exactly what the real client throws
// for each kind of answer from catalog. The real HTTP calls are tested with WireMock in step 4.5
class ProductCatalogTest {

    private final CatalogClient client = mock(CatalogClient.class);
    private final ProductCatalog catalog = new ProductCatalog(client);

    @Test
    void returnsTheProduct() {
        CatalogProduct cleanCode = new CatalogProduct(1L, "Clean Code", new BigDecimal("39.90"));
        when(client.getProduct(1L)).thenReturn(cleanCode);

        assertThat(catalog.getProduct(1L)).isEqualTo(cleanCode);
    }

    @Test
    void catalogAnswering404MeansTheProductDoesNotExist() {
        when(client.getProduct(999L)).thenThrow(httpError(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> catalog.getProduct(999L))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessage("Product 999 does not exist");
    }

    // What RestClient throws when there is no answer at all: connection refused, or a timeout
    @Test
    void noAnswerFromCatalogMeansItIsUnavailable() {
        when(client.getProduct(1L)).thenThrow(new ResourceAccessException("I/O error: Connection refused"));

        assertThatThrownBy(() -> catalog.getProduct(1L)).isInstanceOf(CatalogUnavailableException.class);
    }

    @Test
    void catalogFailingItselfMeansItIsUnavailable() {
        when(client.getProduct(1L)).thenThrow(HttpServerErrorException.create(
                HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error", HttpHeaders.EMPTY, null, null));

        assertThatThrownBy(() -> catalog.getProduct(1L)).isInstanceOf(CatalogUnavailableException.class);
    }

    // A 400 from catalog means OUR request was wrong: a bug in cart, so it is not hidden behind our own exceptions
    // Spring Cloud LoadBalancer's answer when no catalog instance runs at all (the real message is checked in
    // CatalogNoInstancesIntegrationTest), and any other IllegalStateException, which is a bug and is not hidden
    @Test
    void noRunningCatalogMeansItIsUnavailableButOtherIllegalStatesAreBugs() {
        when(client.getProduct(1L)).thenThrow(new IllegalStateException("No instances available for catalog-service"));
        assertThatThrownBy(() -> catalog.getProduct(1L)).isInstanceOf(CatalogUnavailableException.class);

        when(client.getProduct(2L)).thenThrow(new IllegalStateException("Something else"));
        assertThatThrownBy(() -> catalog.getProduct(2L)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void otherClientErrorsAreNotTranslated() {
        when(client.getProduct(1L)).thenThrow(httpError(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> catalog.getProduct(1L)).isInstanceOf(HttpClientErrorException.BadRequest.class);
    }

    // create() returns the subclass the real client throws, e.g. HttpClientErrorException.NotFound for 404
    private static HttpClientErrorException httpError(HttpStatus status) {
        return HttpClientErrorException.create(status, status.getReasonPhrase(), HttpHeaders.EMPTY, null, null);
    }
}
