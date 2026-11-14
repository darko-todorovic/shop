package com.shop.order.catalog;

import com.shop.order.config.LoadBalancerErrors;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;

// Reserving stock in catalog. The only place in order that knows catalog is reached over HTTP: it turns the HTTP
// client's exceptions into order's own, like CustomerCart does for cart. It takes plain values, not an Order:
// the catalog package does not depend on the order code that uses it
@Component
public class StockReservations {

    private final CatalogClient client;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    public StockReservations(CatalogClient client, @Qualifier("catalogCircuitBreaker") CircuitBreaker circuitBreaker,
                             @Qualifier("catalogRetry") Retry retry) {
        this.client = client;
        this.circuitBreaker = circuitBreaker;
        this.retry = retry;
    }

    // All or nothing: catalog reserves every item, or none. Sending the same order id again reserves nothing more, so
    // a retry is safe (step 10.4). The retry is the OUTER layer: every single try passes the circuit breaker and is
    // counted there. Once the circuit is open, a try fails at once with CallNotPermittedException, which the retry
    // does not repeat (it is not CatalogUnavailableException)
    public void reserve(long orderId, List<StockReservationRequest.Item> items) {
        Runnable oneTry = CircuitBreaker.decorateRunnable(circuitBreaker, () -> reserveOnce(orderId, items));
        try {
            Retry.decorateRunnable(retry, oneTry).run();
        } catch (CallNotPermittedException e) {
            // The circuit is open: catalog was not even asked. Unavailable, like when it does not answer: 503 at once
            throw new CatalogUnavailableException(e);
        }
    }

    // One call to catalog, and what its answer means for order
    private void reserveOnce(long orderId, List<StockReservationRequest.Item> items) {
        try {
            client.reserveStock(new StockReservationRequest(orderId, items));
        } catch (HttpClientErrorException.Conflict e) {
            // catalog answered 409. Its body is a ProblemDetail; read only the part we need from it
            CatalogConflict conflict = e.getResponseBodyAs(CatalogConflict.class);
            if (conflict != null && conflict.shortages() != null && !conflict.shortages().isEmpty()) {
                throw new NotEnoughStockException(conflict.shortages());
            }
            // A 409 without shortages: other changes to the same product kept winning, even after catalog's own
            // retries ("changed by someone else at the same moment"). Nothing was reserved, and a moment later it
            // will most likely work: temporary
            throw new CatalogUnavailableException(e);
        } catch (ResourceAccessException | HttpServerErrorException e) {
            // ResourceAccessException: no answer at all (not running, connection refused, timeout).
            // HttpServerErrorException: catalog answered 5xx, it failed itself
            throw new CatalogUnavailableException(e);
        } catch (IllegalStateException e) {
            // No catalog instance running at all (stopped and signed out of Eureka): unavailable too.
            // Any other IllegalStateException is a bug and stays a 500
            if (LoadBalancerErrors.isNoInstanceAvailable(e)) {
                throw new CatalogUnavailableException(e);
            }
            throw e;
        }
        // Any other error is a bug in order, not catalog's state: 400 (our request was wrong) or 401/403 (catalog
        // refused our token). Not caught here, so it ends as a 500
    }

    // The part of catalog's 409 answer that order reads. The rest (type, title, status, detail, instance) is ignored
    public record CatalogConflict(List<NotEnoughStockException.Shortage> shortages) {
    }
}
