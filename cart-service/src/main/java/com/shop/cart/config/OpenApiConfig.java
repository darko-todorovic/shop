package com.shop.cart.config;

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

// cart's API description (/v3/api-docs), shown in the gateway's Swagger UI (step 11.3). Like catalog's OpenApiConfig
// (copied: services share no code), with one difference: every cart operation needs a customer's token, so the login
// applies to all of them at once instead of operation by operation
@Configuration
public class OpenApiConfig {

    private static final String KEYCLOAK = "keycloak";

    // The Keycloak addresses are built from the issuer-uri the service uses to check tokens: written down only once
    @Bean
    OpenAPI cartOpenApi(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuerUri) {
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
                        .title("Cart API")
                        .version("1")
                        .description("The logged-in customer's shopping cart"))
                // Called through the gateway: Swagger UI completes "/api" with its own address
                .servers(List.of(new Server().url("/api").description("Through the gateway")))
                .components(new Components().addSecuritySchemes(KEYCLOAK, keycloak))
                .addSecurityItem(new SecurityRequirement().addList(KEYCLOAK));
    }
}
