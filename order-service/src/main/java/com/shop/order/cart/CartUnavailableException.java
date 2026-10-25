package com.shop.order.cart;

// cart-service could not give an answer: it is not running, it did not answer in time, or it failed itself (5xx).
// Temporary from order's point of view: the same request may work a moment later
public class CartUnavailableException extends RuntimeException {

    public CartUnavailableException(Throwable cause) {
        super("cart-service is unavailable", cause);
    }
}
