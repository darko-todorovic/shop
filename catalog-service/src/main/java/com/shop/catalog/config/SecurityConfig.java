package com.shop.catalog.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    // The rules every request passes BEFORE it reaches a controller. They are checked from top to bottom:
    // the first rule that matches the request decides.
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) {
        http
                .authorizeHttpRequests(auth -> auth
                        // Anyone may browse the catalog, without logging in
                        .requestMatchers(HttpMethod.GET, "/products/**", "/categories/**").permitAll()
                        // The API description is public too (the gateway's Swagger UI reads it, step 11.3)
                        .requestMatchers("/v3/api-docs/**").permitAll()
                        // Spring Boot's error page, used when an error happens outside our controllers
                        .requestMatchers("/error").permitAll()
                        // Internal endpoints for other services (stock reservations). Only service accounts have the
                        // "service" role (Keycloak client order-service, step 6.5); no user has it, not even an admin
                        .requestMatchers("/internal/**").hasRole("service")
                        // Everything else (create, change, delete, and any unknown URL) needs the admin role
                        .anyRequest().hasRole("admin"))
                // Accept "Authorization: Bearer <JWT>" and check the token (signature, issuer, expiry)
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
                // No HTTP session: every request must bring its own token
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // CSRF attacks need a browser that sends credentials automatically (cookies).
                // Our clients send the token themselves in a header, so CSRF protection is not needed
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
