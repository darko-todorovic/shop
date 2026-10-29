package com.shop.order.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

// order-service's own tokens from Keycloak (client credentials). Spring Boot already creates, from
// spring.security.oauth2.client.*, the registrations (ClientRegistrationRepository: client id, secret, token URL)
// and an in-memory store for the tokens it got (OAuth2AuthorizedClientService). The manager that uses both is ours
@Configuration(proxyBeanMethods = false)
public class ServiceTokenConfig {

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
}
