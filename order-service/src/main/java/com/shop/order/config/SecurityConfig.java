package com.shop.order.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

// The same setup as in cart-service (copied, like everything services have in common). It is here from the first
// step: the shared settings in config-repo/ already expose POST /actuator/refresh, which must not be open to anyone.
// An order always belongs to a logged-in customer, so nothing else is public (except Spring Boot's error page)
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) {
        http
                .authorizeHttpRequests(auth -> auth
                        // Spring Boot's error page, used when an error happens outside our controllers
                        .requestMatchers("/error").permitAll()
                        // "Is order running?" may be asked by anyone (and later by monitoring tools)
                        .requestMatchers("/actuator/health").permitAll()
                        // The other management endpoints, such as POST /actuator/refresh, change how the service
                        // runs: admins only
                        .requestMatchers("/actuator/**").hasRole("admin")
                        // The API description is public: the gateway's Swagger UI reads it (step 11.3)
                        .requestMatchers("/v3/api-docs/**").permitAll()
                        // Everything else needs the customer role. An admin is not a customer: 403
                        .anyRequest().hasRole("customer"))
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
