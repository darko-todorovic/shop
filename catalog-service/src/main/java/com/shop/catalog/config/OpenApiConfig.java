package com.shop.catalog.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.OAuthFlow;
import io.swagger.v3.oas.models.security.OAuthFlows;
import io.swagger.v3.oas.models.security.Scopes;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    // Name of the security scheme; operations that need a token refer to it with @SecurityRequirement(name = KEYCLOAK)
    public static final String KEYCLOAK = "keycloak";

    // The top of /v3/api-docs: title, description, and HOW to log in. Swagger UI turns the security scheme
    // into an "Authorize" button. The Keycloak addresses are built from the same issuer-uri the service uses
    // to check tokens, so they are written down only once.
    @Bean
    OpenAPI catalogOpenApi(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuerUri) {
        OAuthFlow authorizationCode = new OAuthFlow()
                .authorizationUrl(issuerUri + "/protocol/openid-connect/auth")
                .tokenUrl(issuerUri + "/protocol/openid-connect/token")
                .scopes(new Scopes().addString("openid", "Sign in with OpenID Connect"));

        SecurityScheme keycloak = new SecurityScheme()
                .type(SecurityScheme.Type.OAUTH2)
                .description("Log in with Keycloak. Use bob / bob (admin) to create, change and delete.")
                .flows(new OAuthFlows().authorizationCode(authorizationCode));

        return new OpenAPI()
                .info(new Info()
                        .title("Catalog API")
                        .version("1")
                        .description("Products, categories and stock of the shop"))
                // Where the operations are called: through the gateway (step 11.3). A relative address, so Swagger UI
                // completes it with its own: http://localhost:8080/api/products/1 from the gateway's page
                .servers(List.of(new Server().url("/api").description("Through the gateway")))
                .components(new Components().addSecuritySchemes(KEYCLOAK, keycloak));
    }
}
