package com.shop.order.error;

import com.shop.order.OrderNotFoundException;
import com.shop.order.cart.CartUnavailableException;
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
// unknown URL, wrong HTTP method...). Only the parts order needs so far are copied; checkout (6.6) adds more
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

    // Everything we did not expect (a bug, the database is down...). The client gets a neutral message;
    // the real cause goes to the log only, because exception messages can reveal internals
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ProblemDetail handleUnexpected(Exception e) {
        log.error("Unexpected error", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on our side");
    }
}
