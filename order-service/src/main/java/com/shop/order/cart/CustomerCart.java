package com.shop.order.cart;

import com.shop.order.config.LoadBalancerErrors;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

// The cart of the customer whose request order is handling (the relayed token decides whose).
// The only place in order that knows the cart comes from another service over HTTP: it turns the HTTP client's
// exceptions into order's own, so the rest of order (checkout, the error handler) never sees cart's status codes
@Component
public class CustomerCart {

    private final CartClient client;

    public CustomerCart(CartClient client) {
        this.client = client;
    }

    public CartContents getContents() {
        try {
            return client.getCart();
        } catch (ResourceAccessException | HttpServerErrorException e) {
            // ResourceAccessException: no answer at all (not running, connection refused, timeout).
            // HttpServerErrorException: cart answered 5xx, for example its own 503 when Redis or catalog is down
            throw new CartUnavailableException(e);
        } catch (IllegalStateException e) {
            // No cart instance running at all (stopped and signed out of Eureka): unavailable too.
            // Any other IllegalStateException is a bug and stays a 500
            if (LoadBalancerErrors.isNoInstanceAvailable(e)) {
                throw new CartUnavailableException(e);
            }
            throw e;
        }
        // A 401 or 403 from cart means it did not accept the token order relayed, although order accepted the very
        // same token a moment earlier: a bug (or the token expired in those milliseconds). Nothing the customer
        // can fix, so it is not caught here and ends as a 500
    }
}
