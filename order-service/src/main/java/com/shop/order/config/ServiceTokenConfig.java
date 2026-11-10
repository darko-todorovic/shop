package com.shop.order.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.security.oauth2.client.web.client.RequestAttributePrincipalResolver;
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer;

// order-service's own tokens from Keycloak (client credentials), and the HTTP clients that send them. Spring Boot
// already creates, from spring.security.oauth2.client.*, the registrations (ClientRegistrationRepository: client id,
// secret, token URL) and an in-memory store for the tokens it got (OAuth2AuthorizedClientService). The manager that
// uses both, and the interceptor that puts the token on the requests, are ours
@Configuration(proxyBeanMethods = false)
public class ServiceTokenConfig {

    // Our name for order-service's Keycloak client: spring.security.oauth2.client.registration.order-service.*
    private static final String ORDER_SERVICE = "order-service";

    // Asked for a token, the manager looks into the store first. A stored token that is still valid is simply
    // returned: no request to Keycloak. Without one, or when it expires within the next 60 seconds (the "clock skew",
    // so it cannot expire on its way to catalog), it gets a new one from Keycloak and stores it.
    // This kind of manager works on any thread, also outside an HTTP request (Kafka listeners in Phase 7); the other
    // one (DefaultOAuth2AuthorizedClientManager) needs the current HTTP request
    @Bean
    OAuth2AuthorizedClientManager authorizedClientManager(ClientRegistrationRepository registrations,
                                                          OAuth2AuthorizedClientService authorizedClients) {
        AuthorizedClientServiceOAuth2AuthorizedClientManager manager =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, authorizedClients);
        // The only grant it may use: client credentials (no user, no login page, no refresh token)
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials()
                .build());
        return manager;
    }

    // Spring Security's interceptor, for the groups of other services' /internal/** endpoints only: catalog (stock
    // reservations) and payment (payment pages). Before each request it asks the manager above for order-service's
    // token, stored or new from Keycloak, and sets "Authorization: Bearer". The "cart" group keeps relaying the
    // customer's token instead (CartClientConfig)
    @Bean
    RestClientHttpServiceGroupConfigurer serviceTokenForInternalCalls(OAuth2AuthorizedClientManager manager,
                                                                      OAuth2AuthorizedClientService authorizedClients) {
        OAuth2ClientHttpRequestInterceptor serviceToken = new OAuth2ClientHttpRequestInterceptor(manager);

        // Whose token: always order-service's
        serviceToken.setClientRegistrationIdResolver(request -> ORDER_SERVICE);

        // Under which name the token is stored: the request attribute set below, "order-service".
        // Spring's default is the logged-in user. During alice's checkout it would store a token "for alice", during
        // carol's another one "for carol", and so on: a trip to Keycloak per customer, and a store that only grows.
        // But this token belongs to order-service, whoever's checkout it is: one token, shared by all requests
        serviceToken.setPrincipalResolver(new RequestAttributePrincipalResolver());

        // A service answers 401: it no longer accepts the stored token (for example, Keycloak was recreated and signs
        // with new keys). Forget the stored token, so the next request fetches a new one instead of failing until
        // the old one expires
        serviceToken.setAuthorizationFailureHandler(
                OAuth2ClientHttpRequestInterceptor.authorizationFailureHandler(authorizedClients));

        return groups -> groups.filterByName("catalog", "payment").forEachClient((group, builder) -> builder
                .defaultRequest(request -> request.attributes(
                        RequestAttributePrincipalResolver.principal(ORDER_SERVICE)))
                .requestInterceptor(serviceToken));
    }
}
