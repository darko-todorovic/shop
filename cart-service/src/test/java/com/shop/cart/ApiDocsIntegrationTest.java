package com.shop.cart;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static org.assertj.core.api.Assertions.assertThat;

// cart's API description (step 11.3), as the gateway's Swagger UI reads it. The same annotations as
// ActuatorIntegrationTest, so both share one Spring context
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiDocsIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    // Public (no token), every operation behind the Keycloak login, and called through the gateway
    @Test
    void theApiDescriptionIsPublicAndPointsToTheGateway() {
        assertThat(mvc.get().uri("/v3/api-docs"))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"info": {"title": "Cart API"},
                         "servers": [{"url": "/api"}],
                         "security": [{"keycloak": []}],
                         "components": {"securitySchemes": {"keycloak": {"type": "oauth2"}}}}
                        """);
    }
}
