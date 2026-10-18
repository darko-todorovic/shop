package com.shop.cart.catalog;

// catalog-service could not give an answer: it is not running, it did not answer in time, or it failed itself (5xx).
// Temporary from cart's point of view: the same request may work a moment later
public class CatalogUnavailableException extends RuntimeException {

    public CatalogUnavailableException(Throwable cause) {
        super("catalog-service is unavailable", cause);
    }
}
