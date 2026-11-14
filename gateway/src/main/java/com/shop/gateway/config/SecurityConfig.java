package com.shop.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.List;

// Who gets through the gateway at all (step 11.2). The same token check as in every service (signature, issuer,
// expiry), done once more at the door: a request with a missing, broken or expired token is answered 401 here and
// never reaches a service. The services still check the token themselves, and decide about ROLES (admin, customer):
// two locks instead of one, DEFENSE IN DEPTH. A mistake in one place (a service forgets a rule, the gateway routes
// something by accident) does not open the door by itself.
// The token is forwarded unchanged: the services need it to know who is asking
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) {
        http
                .authorizeHttpRequests(auth -> auth
                        // Reading the catalog is public, like in catalog-service itself
                        .requestMatchers(HttpMethod.GET, "/api/products/**", "/api/categories/**").permitAll()
                        // The API documentation (step 11.3): Swagger UI's page, its settings (/v3/api-docs/...), and
                        // the services' descriptions it fetches. Trying an operation out still needs a token
                        .requestMatchers(HttpMethod.GET, "/api/docs/**").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        // "Is the gateway running?" may be asked by anyone; the other management endpoints by admins
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/actuator/**").hasRole("admin")
                        // Spring Boot's error page, used when an error happens outside a route
                        .requestMatchers("/error").permitAll()
                        // Everything the routes lead to: a valid token, whoever it belongs to (roles: the service's job)
                        .requestMatchers("/api/**").authenticated()
                        // Anything else is not the gateway's business: refused before any route is looked at. That
                        // covers /internal/** explicitly, in addition to "no route leads there" (step 11.1)
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
                // CORS with the CorsConfigurationSource below. Spring Security answers a browser's preflight request
                // (OPTIONS) itself, before the token check: the browser sends no token with it
                .cors(Customizer.withDefaults())
                // No HTTP session: every request must bring its own token
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // CSRF protection is not needed: clients send the token in a header, not in a cookie
                .csrf(csrf -> csrf.disable());
        return http.build();
    }

    // CORS: a browser lets a web page call another origin (scheme + host + port) only when that origin says so. The
    // Angular app comes from http://localhost:4200 (Phase 12), the API is http://localhost:8080: two origins. Before a
    // call with a token or JSON, the browser asks first (preflight: OPTIONS with Origin and the method and headers it
    // wants to use), and sends the real request only if the answer allows it. Allowed here, once, for all services
    // behind the gateway (the services themselves allow no other origin: browsers only ever talk to the gateway)
    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${gateway.cors.allowed-origins}") List<String> allowedOrigins) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(allowedOrigins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
        // What the Angular app sends: its token, JSON, and the checkout's Idempotency-Key (step 7.6)
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
        // Response headers the page's JavaScript may read besides the simple ones: where a new order lives
        cors.setExposedHeaders(List.of("Location"));
        // No cookies: the token travels in the Authorization header, which needs no "credentials" mode
        cors.setAllowCredentials(false);
        // The browser may remember a preflight's answer for an hour instead of asking before every call
        cors.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    // Builds the logged-in user from a valid token, with the Keycloak role converter for the authorities (needed for
    // /actuator/**; the routes only ask for "authenticated")
    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new KeycloakRealmRoleConverter());
        return converter;
    }
}
