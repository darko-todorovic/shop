package com.shop.order.catalog;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

// A plain unit test, like CustomerCartTest: the HTTP client is a Mockito mock that throws exactly what the real client
// throws. Reading catalog's 409 body needs a real HTTP answer, so that part is in CatalogClientIntegrationTest
class StockReservationsTest {

    private static final List<StockReservationRequest.Item> ONE_CHESS_SET =
            List.of(new StockReservationRequest.Item(25L, 1));

    private final CatalogClient client = mock(CatalogClient.class);
    private final StockReservations reservations = new StockReservations(client);

    @Test
    void sendsTheOrderAndItsItems() {
        reservations.reserve(17, ONE_CHESS_SET);

        verify(client).reserveStock(new StockReservationRequest(17L, ONE_CHESS_SET));
    }

    // What RestClient throws when there is no answer at all: connection refused, or a timeout
    @Test
    void noAnswerFromCatalogMeansItIsUnavailable() {
        doThrow(new ResourceAccessException("I/O error: Read timed out")).when(client).reserveStock(any());

        assertThatThrownBy(() -> reservations.reserve(17, ONE_CHESS_SET))
                .isInstanceOf(CatalogUnavailableException.class);
    }

    @Test
    void catalogFailingItselfMeansItIsUnavailable() {
        doThrow(HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                HttpHeaders.EMPTY, null, null)).when(client).reserveStock(any());

        assertThatThrownBy(() -> reservations.reserve(17, ONE_CHESS_SET))
                .isInstanceOf(CatalogUnavailableException.class);
    }

    // catalog refusing order-service's own token is a bug in our setup, not a temporary problem: not hidden
    @Test
    void catalogRejectingOurTokenIsNotTranslated() {
        doThrow(HttpClientErrorException.create(HttpStatus.FORBIDDEN, "Forbidden", HttpHeaders.EMPTY, null, null))
                .when(client).reserveStock(any());

        assertThatThrownBy(() -> reservations.reserve(17, ONE_CHESS_SET))
                .isInstanceOf(HttpClientErrorException.Forbidden.class);
    }
}
