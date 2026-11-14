package com.shop.order.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;

import java.net.SocketTimeoutException;
import java.time.Duration;

// The rules for order's calls to other services (step 10.4), one place for both: catalog's adapter
// (StockReservations) and payment's (PaymentPages) each get their own retry and circuit breaker made here
// (catalog/CatalogResilienceConfig, payment/PaymentResilienceConfig). Each adapter throws its own "unavailable"
// exception for a temporary failure; that is the exception these rules react to. Anything else (out of stock, a bug)
// passes straight through: never retried, and not a failure of the other service
public final class Resilience {

    private static final Logger log = LoggerFactory.getLogger(Resilience.class);

    private Resilience() {
    }

    // Tries a call again when it failed fast: refused, 5xx, no instance. Not when it timed out: the other service is
    // slow, most likely overloaded, and every retry would add to its load. With many customers at once, retries
    // multiply the requests exactly when the service can least take them: a RETRY STORM. The pauses grow (wait, then
    // twice as long) and are random +-50% (jitter), so clients that failed together do not come back together
    public static Retry retry(String name, Class<? extends Throwable> unavailable, int maxAttempts, Duration wait) {
        Retry retry = Retry.of(name, RetryConfig.custom()
                .maxAttempts(maxAttempts)
                .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(wait, 2.0, 0.5))
                .retryOnException(e -> unavailable.isInstance(e) && !timedOut(e))
                .build());
        retry.getEventPublisher().onRetry(event -> log.info("Retry {}: attempt {} failed ({}), trying again in {} ms",
                name, event.getNumberOfRetryAttempts(), rootCause(event.getLastThrowable()),
                event.getWaitInterval().toMillis()));
        return retry;
    }

    // Stops calling a service that keeps failing. CLOSED (normal): every call goes through, and the last 10 are
    // counted. When at least half of them failed (and at least 5 were made), it OPENS: for openFor, every call fails at
    // once with CallNotPermittedException, without even trying. The other service gets time to recover, and order's
    // customers get a quick answer instead of waiting for timeouts. Then HALF_OPEN: 2 trial calls go through; if they
    // work it CLOSES, if not it OPENS again. Only the "unavailable" exception counts as a failure
    public static CircuitBreaker circuitBreaker(String name, Class<? extends Throwable> unavailable, Duration openFor) {
        CircuitBreaker circuitBreaker = CircuitBreaker.of(name, CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(openFor)
                .permittedNumberOfCallsInHalfOpenState(2)
                .recordExceptions(unavailable)
                .build());
        circuitBreaker.getEventPublisher().onStateTransition(event -> log.warn("Circuit breaker {}: {}", name,
                event.getStateTransition()));
        return circuitBreaker;
    }

    // Did the call run into its read (or connect) timeout? Then the other service was too slow, not refusing
    private static boolean timedOut(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private static String rootCause(Throwable e) {
        return e == null ? "-" : NestedExceptionUtils.getMostSpecificCause(e).toString();
    }
}
