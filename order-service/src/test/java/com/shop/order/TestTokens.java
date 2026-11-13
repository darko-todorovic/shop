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
        return user(id, role, "token");
    }

    // The same, with the token's text chosen by the test, to check where order sends it (token relay).
    // The email claim is made from the id, like Keycloak's real users: alice-id -> alice@example.com
    // Everything goes into ONE .jwt(...) call: each call starts a new token, so a second call would lose the first's
    // claims, and with them the role
    public static JwtRequestPostProcessor user(String id, String role, String tokenValue) {
        return jwt()
                .jwt(token -> token.tokenValue(tokenValue).subject(id)
                        .claim("email", id.replace("-id", "") + "@example.com")
                        .claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(new KeycloakRealmRoleConverter());
    }
}
