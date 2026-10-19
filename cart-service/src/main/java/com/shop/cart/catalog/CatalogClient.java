package com.shop.cart.catalog;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

// catalog-service's API, as far as cart needs it, written as a Java interface. There is no implementation in our
// code: Spring creates one, and every method call becomes an HTTP request. getProduct(5) sends
//   GET http://catalog-service/products/5
// and turns the JSON answer into a CatalogProduct. "catalog-service" is a name from the Eureka registry, not a host:
// Spring Cloud LoadBalancer replaces it with one running instance's address, e.g. 172.28.128.1:8081, for every
// request (spring.http.serviceclient.catalog.base-url=lb://catalog-service).
// It looks like a controller on purpose: the same annotations describe the other side of the same HTTP call
@HttpExchange("/products")
public interface CatalogClient {

    @GetExchange("/{id}")
    CatalogProduct getProduct(@PathVariable Long id);
}
