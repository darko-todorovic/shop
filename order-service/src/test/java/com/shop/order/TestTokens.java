package com.shop.order;

import com.shop.order.config.KeycloakRealmRoleConverter;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

import java.util.List;
import java.util.Map;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

// Fake JWTs for MockMvc requests: no Keycloak needed, no signature checked. A copy of cart-service's: an order
// belongs to one user, so the tests choose the user's id (the "sub" claim) as well as the role
public final class TestTokens {

    private TestTokens() {
    }

    // Usage: mvc.get().uri("/orders").with(user("alice-id", "customer"))
    public static JwtRequestPostProcessor user(String id, String role) {
        return jwt()
                .jwt(token -> token.subject(id).claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(new KeycloakRealmRoleConverter());
    }
}
