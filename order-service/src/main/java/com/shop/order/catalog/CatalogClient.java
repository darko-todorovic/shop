package com.shop.order.catalog;

import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

// catalog-service's internal API, as far as order needs it. reserveStock(...) sends
//   POST http://catalog-service/internal/stock-reservations
// with order-service's OWN token (CatalogClientConfig), not the customer's: alice may not reserve stock herself.
// The answer's body is not read (void): order only needs to know that it worked. Errors come as exceptions
// (409 not enough stock, 5xx, no answer); turning them into order's own exceptions comes with checkout (6.6)
@HttpExchange("/internal/stock-reservations")
public interface CatalogClient {

    @PostExchange
    void reserveStock(@RequestBody StockReservationRequest request);
}
