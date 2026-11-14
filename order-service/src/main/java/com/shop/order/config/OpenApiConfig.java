package com.shop.order.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.OAuthFlow;
import io.swagger.v3.oas.models.security.OAuthFlows;
import io.swagger.v3.oas.models.security.Scopes;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

// order's API description (/v3/api-docs), shown in the gateway's Swagger UI (step 11.3). Like cart's: every operation
// needs a customer's token, so the login applies to all of them at once
@Configuration
public class OpenApiConfig {

    private static final String KEYCLOAK = "keycloak";

    @Bean
    OpenAPI orderOpenApi(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuerUri) {
        OAuthFlow authorizationCode = new OAuthFlow()
                .authorizationUrl(issuerUri + "/protocol/openid-connect/auth")
                .tokenUrl(issuerUri + "/protocol/openid-connect/token")
                .scopes(new Scopes().addString("openid", "Sign in with OpenID Connect"));

        SecurityScheme keycloak = new SecurityScheme()
                .type(SecurityScheme.Type.OAUTH2)
                .description("Log in with Keycloak as a customer: alice / alice.")
                .flows(new OAuthFlows().authorizationCode(authorizationCode));

        return new OpenAPI()
                .info(new Info()
                        .title("Order API")
                        .version("1")
                        .description("The logged-in customer's orders, and checkout. A checkout needs an "
                                + "Idempotency-Key header: a new UUID for every attempt, the same one for its retries"))
                // Called through the gateway: Swagger UI completes "/api" with its own address
                .servers(List.of(new Server().url("/api").description("Through the gateway")))
                .components(new Components().addSecuritySchemes(KEYCLOAK, keycloak))
                .addSecurityItem(new SecurityRequirement().addList(KEYCLOAK));
    }
}
