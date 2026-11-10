package com.shop.order.payment;

import com.shop.order.config.LoadBalancerErrors;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;

// The order's payment page, from payment-service. The only place in order that knows payment is another service
// reached over HTTP: it turns the HTTP client's exceptions into order's own, like CustomerCart and StockReservations
@Component
public class PaymentPages {

    private final PaymentClient client;

    public PaymentPages(PaymentClient client) {
        this.client = client;
    }

    // payment keeps ONE page per order: asking again for the same order (a retry) returns the same page
    public CheckoutSession open(long orderId, List<CheckoutSessionRequest.Item> items) {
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
