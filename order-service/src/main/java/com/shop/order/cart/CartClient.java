package com.shop.order.cart;

import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

// cart-service's API, as far as order needs it. getCart() sends  GET http://cart-service/cart  ("cart-service" is a
// Eureka name, see config-repo/order-service.properties). There is no customer id in the URL: cart takes it from
// the token. So this call needs the customer's own token, which BearerTokenRelay adds to every request of this client
@HttpExchange("/cart")
public interface CartClient {

    @GetExchange
    CartContents getCart();
}
