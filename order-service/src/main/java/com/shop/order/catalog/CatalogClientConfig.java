package com.shop.order.catalog;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.security.oauth2.client.web.client.RequestAttributePrincipalResolver;
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer;
import org.springframework.web.service.registry.ImportHttpServices;

// Registers CatalogClient as a bean, in the HTTP service group "catalog" (base URL and timeouts from
// spring.http.serviceclient.catalog.*), and makes every request of that group carry order-service's own token
@Configuration(proxyBeanMethods = false)
@ImportHttpServices(group = "catalog", types = CatalogClient.class)
class CatalogClientConfig {

    // Our name for order-service's Keycloak client: spring.security.oauth2.client.registration.order-service.*
    private static final String ORDER_SERVICE = "order-service";

    // Spring Security's interceptor, for the "catalog" group only: before each request it asks the manager
    // (ServiceTokenConfig) for order-service's token, stored or new from Keycloak, and sets "Authorization: Bearer".
    // The "cart" group keeps relaying the customer's token instead (CartClientConfig)
    @Bean
    RestClientHttpServiceGroupConfigurer catalogServiceToken(OAuth2AuthorizedClientManager manager,
                                                             OAuth2AuthorizedClientService authorizedClients) {
        OAuth2ClientHttpRequestInterceptor serviceToken = new OAuth2ClientHttpRequestInterceptor(manager);

        // Whose token: always order-service's
        serviceToken.setClientRegistrationIdResolver(request -> ORDER_SERVICE);

        // Under which name the token is stored: the request attribute set below, "order-service".
        // Spring's default is the logged-in user. During alice's checkout it would store a token "for alice", during
        // carol's another one "for carol", and so on: a trip to Keycloak per customer, and a store that only grows.
        // But this token belongs to order-service, whoever's checkout it is: one token, shared by all requests
        serviceToken.setPrincipalResolver(new RequestAttributePrincipalResolver());

        // catalog answers 401: it no longer accepts the stored token (for example, Keycloak was recreated and signs
        // with new keys). Forget the stored token, so the next request fetches a new one instead of failing until
        // the old one expires
        serviceToken.setAuthorizationFailureHandler(
                OAuth2ClientHttpRequestInterceptor.authorizationFailureHandler(authorizedClients));

        return groups -> groups.filterByName("catalog").forEachClient((group, builder) -> builder
                .defaultRequest(request -> request.attributes(
                        RequestAttributePrincipalResolver.principal(ORDER_SERVICE)))
                .requestInterceptor(serviceToken));
    }
}
