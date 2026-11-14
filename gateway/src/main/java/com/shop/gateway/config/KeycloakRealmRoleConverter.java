package com.shop.gateway.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Collection;
import java.util.List;
import java.util.Map;

// A COPY of catalog-service's converter, on purpose: services share no code
// (see "Services share no code" in docs/PLAN.md).
//
// Keycloak puts a user's roles into the token as  "realm_access": {"roles": ["customer", ...]}.
// Spring Security knows nothing about that claim: by default it reads "scope" and creates SCOPE_openid, SCOPE_email...
// This converter turns every realm role into a Spring authority with the ROLE_ prefix: "customer" -> "ROLE_customer",
// which is what hasRole("customer") checks.
public class KeycloakRealmRoleConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
        if (realmAccess == null || !(realmAccess.get("roles") instanceof Collection<?> roles)) {
            return List.of(); // a token without realm roles: authenticated, but no roles
        }
        return roles.stream()
                .<GrantedAuthority>map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .toList();
    }
}
