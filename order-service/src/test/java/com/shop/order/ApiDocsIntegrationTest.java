package com.shop.order;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static org.assertj.core.api.Assertions.assertThat;

// order's API description (step 11.3), as the gateway's Swagger UI reads it
@IntegrationTest
class ApiDocsIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    // Public (no token), every operation behind the Keycloak login, called through the gateway, and only the public
    // API: checkout and "my orders"
    @Test
    void theApiDescriptionIsPublicAndPointsToTheGateway() {
        assertThat(mvc.get().uri("/v3/api-docs"))
                .hasStatusOk()
                .bodyJson().isLenientlyEqualTo("""
                        {"info": {"title": "Order API"},
                         "servers": [{"url": "/api"}],
                         "security": [{"keycloak": []}],
                         "paths": {"/orders": {}, "/orders/{id}": {}}}
                        """);
    }
}
