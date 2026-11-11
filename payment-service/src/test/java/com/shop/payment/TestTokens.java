package com.shop.payment;

import com.shop.payment.config.KeycloakRealmRoleConverter;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

import java.util.List;
import java.util.Map;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

// Fake JWTs for MockMvc requests: no Keycloak needed, no signature checked. A copy of order-service's
public final class TestTokens {

    private TestTokens() {
    }

    // Usage: mvc.get().uri("/actuator/health").with(user("bob-id", "admin"))
    // Everything goes into ONE .jwt(...) call: each call starts a new token, so a second call would lose the first's
    // claims, and with them the role
    public static JwtRequestPostProcessor user(String id, String role) {
        return jwt()
                .jwt(token -> token.subject(id).claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(new KeycloakRealmRoleConverter());
    }
}
