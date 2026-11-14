package com.shop.order.payment;

import com.shop.order.config.LoadBalancerErrors;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;
import java.util.function.Supplier;

// The order's payment page, from payment-service. The only place in order that knows payment is another service
// reached over HTTP: it turns the HTTP client's exceptions into order's own, like CustomerCart and StockReservations
@Component
public class PaymentPages {

    private final PaymentClient client;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    public PaymentPages(PaymentClient client, @Qualifier("paymentCircuitBreaker") CircuitBreaker circuitBreaker,
                        @Qualifier("paymentRetry") Retry retry) {
        this.client = client;
        this.circuitBreaker = circuitBreaker;
        this.retry = retry;
    }

    // payment keeps ONE page per order: asking again for the same order (a retry) returns the same page, so a retry is
    // safe (step 10.4). Retry outside, circuit breaker inside, as for catalog (StockReservations)
    public CheckoutSession open(long orderId, List<CheckoutSessionRequest.Item> items) {
        Supplier<CheckoutSession> oneTry = CircuitBreaker.decorateSupplier(circuitBreaker, () -> openOnce(orderId, items));
        try {
            return Retry.decorateSupplier(retry, oneTry).get();
        } catch (CallNotPermittedException e) {
            // The circuit is open: payment was not even asked. Unavailable: 503 at once
            throw new PaymentUnavailableException(e);
        }
    }

    // One call to payment, and what its answer means for order
    private CheckoutSession openOnce(long orderId, List<CheckoutSessionRequest.Item> items) {
        try {
            return client.openCheckoutSession(new CheckoutSessionRequest(orderId, items));
        } catch (ResourceAccessException | HttpServerErrorException e) {
            // ResourceAccessException: no answer at all (not running, connection refused, timeout).
            // HttpServerErrorException: payment answered 5xx, for example its own 503 when Stripe is not available
            throw new PaymentUnavailableException(e);
        } catch (IllegalStateException e) {
            // No payment instance running at all (stopped and signed out of Eureka): unavailable too.
            // Any other IllegalStateException is a bug and stays a 500
            if (LoadBalancerErrors.isNoInstanceAvailable(e)) {
                throw new PaymentUnavailableException(e);
            }
            throw e;
        }
        // Any other error is a bug in order, not payment's state: 400 (our request was wrong) or 401/403 (payment
        // refused our token). Not caught here, so it ends as a 500
    }
}
