package com.shop.payment.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

// The same setup as in order-service (copied, like everything services have in common). payment has no endpoint for
// customers at all: order-service creates payment pages (/internal/**, role "service"), and Stripe sends its
// webhooks. Everything else is closed: an endpoint is opened on purpose, never by forgetting a rule
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) {
        http
                .authorizeHttpRequests(auth -> auth
                        // Spring Boot's error page, used when an error happens outside our controllers
                        .requestMatchers("/error").permitAll()
                        // "Is payment running?" may be asked by anyone (and later by monitoring tools)
                        .requestMatchers("/actuator/health").permitAll()
                        // The other management endpoints, such as POST /actuator/refresh, change how the service
                        // runs: admins only
                        .requestMatchers("/actuator/**").hasRole("admin")
                        // Service-to-service endpoints: only a service's own token (client credentials) carries the
                        // "service" role, never a customer's or an admin's (like catalog's /internal/**)
                        .requestMatchers("/internal/**").hasRole("service")
                        // Stripe's webhooks: Stripe has no Keycloak token. It proves who it is with a signature
                        // instead, which StripeWebhookController checks on every request. POST only
                        .requestMatchers(HttpMethod.POST, "/webhooks/stripe").permitAll()
                        // Anything else: denied for everyone, even with a valid token (403)
                        .anyRequest().denyAll())
                // Accept "Authorization: Bearer <JWT>" and check the token (signature, issuer, expiry)
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
                // No HTTP session: every request must bring its own token
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // CSRF protection is not needed: clients send the token in a header, not in a cookie
                .csrf(csrf -> csrf.disable());
        return http.build();
    }

    // Builds the logged-in user from a valid token, with our Keycloak role converter for the authorities
    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new KeycloakRealmRoleConverter());
        return converter;
    }
}
