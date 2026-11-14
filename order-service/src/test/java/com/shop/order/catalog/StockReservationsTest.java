package com.shop.order.catalog;

import com.shop.order.config.Resilience;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

// The adapter in front of catalog, as a plain unit test: CatalogClient is a Mockito mock that throws exactly what the
// real client throws. The retry and the circuit breaker are the real ones (config/Resilience), with the numbers from
// config-repo except the pauses: 1 ms between tries and 200 ms open, so the test runs quickly. Reading catalog's 409
// body needs a real HTTP answer, so out of stock is in CatalogClientIntegrationTest
class StockReservationsTest {

    private static final List<StockReservationRequest.Item> ONE_CHESS_SET =
            List.of(new StockReservationRequest.Item(25L, 1));

    private final CatalogClient client = mock(CatalogClient.class);
    private final CircuitBreaker circuitBreaker =
            Resilience.circuitBreaker("catalog", CatalogUnavailableException.class, Duration.ofMillis(200));
    private final StockReservations reservations = new StockReservations(client, circuitBreaker,
            Resilience.retry("catalog", CatalogUnavailableException.class, 3, Duration.ofMillis(1)));

    @Test
    void sendsTheOrderAndItsItems() {
        reservations.reserve(17, ONE_CHESS_SET);

        verify(client).reserveStock(new StockReservationRequest(17L, ONE_CHESS_SET));
    }

    @Test
    void catalogFailingItselfMeansItIsUnavailable() {
        doThrow(serverError()).when(client).reserveStock(any());

        assertThatThrownBy(() -> reservations.reserve(17, ONE_CHESS_SET))
                .isInstanceOf(CatalogUnavailableException.class);
    }

    // catalog refusing order-service's own token is a bug in our setup, not a temporary problem: not hidden, and
    // never retried
    @Test
    void catalogRejectingOurTokenIsNotTranslated() {
        doThrow(HttpClientErrorException.create(HttpStatus.FORBIDDEN, "Forbidden", HttpHeaders.EMPTY, null, null))
                .when(client).reserveStock(any());

        assertThatThrownBy(() -> reservations.reserve(17, ONE_CHESS_SET))
                .isInstanceOf(HttpClientErrorException.Forbidden.class);
        verify(client, times(1)).reserveStock(any());
    }

    // ----- Retry (step 10.4) -----

    // Refused at once, then it works: the customer never notices
    @Test
    void aCallThatFailedFastIsTriedAgain() {
        doThrow(new ResourceAccessException("I/O error: Connection refused")).doNothing()
                .when(client).reserveStock(any());

        reservations.reserve(17, ONE_CHESS_SET);

        verify(client, times(2)).reserveStock(any());
    }

    // 3 tries in all, then catalog counts as unavailable (503)
    @Test
    void aCallThatKeepsFailingIsGivenUpAfterThreeTries() {
        doThrow(serverError()).when(client).reserveStock(any());

        assertThatThrownBy(() -> reservations.reserve(17, ONE_CHESS_SET))
                .isInstanceOf(CatalogUnavailableException.class);
        verify(client, times(3)).reserveStock(any());
    }

    // The read timeout: catalog is slow, most likely overloaded. Another try would only add to its load (and keep the
    // customer waiting another timeout): no retry
    @Test
    void aCallThatTimedOutIsNotTriedAgain() {
        doThrow(new ResourceAccessException("I/O error: Read timed out", new SocketTimeoutException("Read timed out")))
                .when(client).reserveStock(any());

        assertThatThrownBy(() -> reservations.reserve(17, ONE_CHESS_SET))
                .isInstanceOf(CatalogUnavailableException.class);
        verify(client, times(1)).reserveStock(any());
    }

    // ----- Circuit breaker (step 10.4) -----

    // Two reservations fail (3 tries each, but the breaker opens after the 5th failed call): from then on catalog is
    // not even asked, every reservation is unavailable at once. After 200 ms (open-for) it lets trial calls through;
    // they work, and it closes again
    @Test
    void afterTooManyFailuresCatalogIsNotAskedForAWhile() {
        doThrow(serverError()).when(client).reserveStock(any());

        assertThatThrownBy(() -> reservations.reserve(17, ONE_CHESS_SET)).isInstanceOf(CatalogUnavailableException.class);
        assertThatThrownBy(() -> reservations.reserve(18, ONE_CHESS_SET)).isInstanceOf(CatalogUnavailableException.class);
        verify(client, times(5)).reserveStock(any());
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        assertThatThrownBy(() -> reservations.reserve(19, ONE_CHESS_SET))
                .isInstanceOf(CatalogUnavailableException.class)
                .hasCauseInstanceOf(CallNotPermittedException.class);
        verify(client, times(5)).reserveStock(any()); // not asked

        // catalog has recovered; once the 200 ms are over, the trial calls go through and close the circuit
        doNothing().when(client).reserveStock(any());
        // (until then the circuit is still open: reserve() throws, and Awaitility tries again)
        await().atMost(Duration.ofSeconds(2)).ignoreExceptions().untilAsserted(() -> {
            reservations.reserve(20, ONE_CHESS_SET);
            reservations.reserve(21, ONE_CHESS_SET);
            assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        });
    }

    private static HttpServerErrorException serverError() {
        return HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", HttpHeaders.EMPTY,
                null, null);
    }
}
