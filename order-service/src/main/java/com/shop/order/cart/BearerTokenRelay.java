package com.shop.order.cart;

import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.io.IOException;

// Token relay: every request order sends to cart carries the token of the customer whose request order is handling.
//
//   alice --Authorization: Bearer <alice's JWT>--> order --Authorization: Bearer <the same JWT>--> cart
//
// An interceptor runs for every request a RestClient sends, just before it goes out, and may change it.
// When order received alice's request, Spring Security checked her token and stored the result (a
// JwtAuthenticationToken, holding the original token text) in the SecurityContextHolder. That holder belongs to the
// THREAD that handles alice's request: on any other thread (@Async, a Kafka listener, a scheduled job) it is empty.
// Without a token there is nobody to relay, and this interceptor refuses to send the request at all
class BearerTokenRelay implements ClientHttpRequestInterceptor {

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken customer)) {
            // A bug in our code, not the client's fault: it ends up as a 500
            throw new IllegalStateException("No customer token to relay: cart can only be called while handling "
                    + "a customer's request");
        }
        request.getHeaders().setBearerAuth(customer.getToken().getTokenValue());
        return execution.execute(request, body);
    }
}
