package com.shop.catalog;

import com.shop.catalog.config.KeycloakRealmRoleConverter;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

import java.util.List;
import java.util.Map;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

// Fake JWTs for MockMvc requests: no Keycloak needed, no signature checked.
// The role goes into realm_access.roles like in a real Keycloak token, and our KeycloakRealmRoleConverter
// turns it into ROLE_<role>, so the tests also check that the converter works.
public final class TestTokens {

    private TestTokens() {
    }

    // Usage: mvc.post().uri("/products").with(withRole("admin"))
    public static JwtRequestPostProcessor withRole(String role) {
        return jwt()
                .jwt(token -> token.claim("realm_access", Map.of("roles", List.of(role))))
                .authorities(new KeycloakRealmRoleConverter());
    }
}
