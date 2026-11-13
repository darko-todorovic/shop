package com.shop.order.error;

import com.shop.order.CheckoutAbandonedException;
import com.shop.order.CheckoutInProgressException;
import com.shop.order.EmptyCartException;
import com.shop.order.OrderNotFoundException;
import com.shop.order.cart.CartUnavailableException;
import com.shop.order.catalog.CatalogUnavailableException;
import com.shop.order.catalog.NotEnoughStockException;
import com.shop.order.payment.PaymentUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

// The same error format as catalog and cart (ProblemDetail, RFC 9457), copied from there: a client should see one
// format from every service. The parent class already handles Spring's own errors (GET /orders/abc -> 400,
// unknown URL, wrong HTTP method...). Only the parts order needs are copied
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(OrderNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ProblemDetail handleOrderNotFound(OrderNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    // Without the cart there is nothing to order (checkout reads it first). Temporary: 503, "try again later".
    // The client is not told why: that cart is a separate service is an internal detail
    @ExceptionHandler(CartUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ProblemDetail handleCartUnavailable(CartUnavailableException e) {
        // e.getCause() is what the HTTP client threw; its message names the request ("I/O error on GET request
        // for http://..."). The innermost cause says what went wrong underneath (refused, timed out, ...)
        log.warn("cart-service unavailable: {} (cause: {})",
                e.getCause().getMessage(), NestedExceptionUtils.getMostSpecificCause(e).toString());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Checkout is temporarily unavailable, please try again later");
    }

    // Checkout with an empty cart: valid request, but the current data does not allow it -> 409
    @ExceptionHandler(EmptyCartException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ProblemDetail handleEmptyCart(EmptyCartException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    // The same Idempotency-Key while the first checkout with it is still running: 409, like Stripe. The client waits
    // a moment and tries again with the same key, and then gets the placed order
    @ExceptionHandler(CheckoutInProgressException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ProblemDetail handleCheckoutInProgress(CheckoutInProgressException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    // The same Idempotency-Key after that checkout was cancelled as abandoned (step 9.3): waiting will not help, the
    // client starts a new checkout with a new key
    @ExceptionHandler(CheckoutAbandonedException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ProblemDetail handleCheckoutAbandoned(CheckoutAbandonedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    // Not enough stock for some products: 409 with each of them, as catalog reported it, so the client can tell the
    // customer what to change: "shortages": [{"productId": 25, "requested": 2, "available": 1}]
    @ExceptionHandler(NotEnoughStockException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ProblemDetail handleNotEnoughStock(NotEnoughStockException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Some products are not available in the requested quantity");
        problem.setProperty("shortages", e.getShortages());
        return problem;
    }

    // catalog gave no clear answer: temporary, 503, the same message as when cart is down
    @ExceptionHandler(CatalogUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ProblemDetail handleCatalogUnavailable(CatalogUnavailableException e) {
        log.warn("catalog-service unavailable: {} (cause: {})",
                e.getCause().getMessage(), NestedExceptionUtils.getMostSpecificCause(e).toString());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Checkout is temporarily unavailable, please try again later");
    }

    // No payment page (payment-service or Stripe not available): the same answer as for cart and catalog. The
    // customer does not need to know which part of the shop is missing
    @ExceptionHandler(PaymentUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ProblemDetail handlePaymentUnavailable(PaymentUnavailableException e) {
        log.warn("payment-service unavailable: {} (cause: {})",
                e.getCause().getMessage(), NestedExceptionUtils.getMostSpecificCause(e).toString());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Checkout is temporarily unavailable, please try again later");
    }

    // Everything we did not expect (a bug, the database is down...). The client gets a neutral message;
    // the real cause goes to the log only, because exception messages can reveal internals
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ProblemDetail handleUnexpected(Exception e) {
        log.error("Unexpected error", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on our side");
    }
}
