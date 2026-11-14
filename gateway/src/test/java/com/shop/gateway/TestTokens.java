package com.shop.gateway;

import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

// Tokens for the gateway tests. The tests send real "Authorization: Bearer ..." headers, so they can check that the
// gateway forwards them; the JwtDecoder is a mock that knows these tokens instead of asking Keycloak for its keys.
// What the real decoder would do with a forged or expired token (throw BadJwtException), the mock does with any other
final class TestTokens {

    static final String ALICE = "Bearer alices-token";
    static final String BOB = "Bearer bobs-token";
    static final String EXPIRED = "Bearer expired-token";

    private TestTokens() {
    }

    static void decodeWith(JwtDecoder decoder) {
        // doThrow/doReturn(...).when(...): stubbing without calling decode(), which the first line makes throw
        doThrow(new BadJwtException("An error occurred while attempting to decode the Jwt: Jwt expired"))
                .when(decoder).decode(anyString());
        doReturn(jwt("alices-token", "alice-id", "customer")).when(decoder).decode("alices-token");
        doReturn(jwt("bobs-token", "bob-id", "admin")).when(decoder).decode("bobs-token");
    }

    private static Jwt jwt(String value, String subject, String role) {
        return Jwt.withTokenValue(value)
                .header("alg", "RS256")
                .subject(subject)
                .claim("realm_access", Map.of("roles", List.of(role)))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
    }
}
