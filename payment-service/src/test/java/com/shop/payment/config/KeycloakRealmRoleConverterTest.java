package com.shop.payment.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// A copy of catalog-service's test, like the converter itself. A plain unit test: no Spring, no web layer,
// no database. Just one class, called directly. Runs in milliseconds.
class KeycloakRealmRoleConverterTest {

    private final KeycloakRealmRoleConverter converter = new KeycloakRealmRoleConverter();

    @Test
    void everyRealmRoleBecomesARoleAuthority() {
        Jwt token = tokenWithClaim("realm_access", Map.of("roles", List.of("admin", "customer")));

        assertThat(converter.convert(token))
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_admin", "ROLE_customer");
    }

    @Test
    void tokenWithoutRealmAccessHasNoRoles() {
        Jwt token = tokenWithClaim("scope", "openid profile email");

        assertThat(converter.convert(token)).isEmpty();
    }

    @Test
    void realmAccessWithoutRolesHasNoRoles() {
        Jwt token = tokenWithClaim("realm_access", Map.of());

        assertThat(converter.convert(token)).isEmpty();
    }

    // A Jwt object built in memory: it is never encoded or signed, the converter only reads its claims
    private static Jwt tokenWithClaim(String name, Object value) {
        return Jwt.withTokenValue("not-a-real-token")
                .header("alg", "none")
                .subject("alice")
                .claim(name, value)
                .build();
    }
}
