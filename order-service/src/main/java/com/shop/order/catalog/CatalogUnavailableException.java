package com.shop.order.catalog;

// catalog-service could not give a clear answer: it is not running, it did not answer in time, or it failed itself.
// Temporary from order's point of view: the same request may work a moment later.
// NOT the same as "nothing was reserved": after a timeout, catalog may have reserved the stock and only its answer
// got lost on the way back
public class CatalogUnavailableException extends RuntimeException {

    public CatalogUnavailableException(Throwable cause) {
        super("catalog-service is unavailable", cause);
    }
}
