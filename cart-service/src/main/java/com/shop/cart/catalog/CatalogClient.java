package com.shop.cart.catalog;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

// catalog-service's API, as far as cart needs it, written as a Java interface. There is no implementation in our
// code: Spring creates one, and every method call becomes an HTTP request. getProduct(5) sends
//   GET http://localhost:8081/products/5
// and turns the JSON answer into a CatalogProduct. The address comes from spring.http.serviceclient.catalog.base-url.
// It looks like a controller on purpose: the same annotations describe the other side of the same HTTP call
@HttpExchange("/products")
public interface CatalogClient {

    @GetExchange("/{id}")
    CatalogProduct getProduct(@PathVariable Long id);
}
