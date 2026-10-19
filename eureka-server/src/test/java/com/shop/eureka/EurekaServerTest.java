package com.shop.eureka;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

// Starts the Eureka server with the dev settings from config-repo/ and asks for its registry, the list services
// fetch to find each other. Nobody has registered in the test, so it is empty.
// A real server on a random port, not MockMvc: Eureka's REST API is served by Jersey (a web framework Eureka brings
// along), not by Spring MVC, so MockMvc cannot reach it (it answered 404)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EurekaServerTest {

    @LocalServerPort
    int port;

    @Test
    void registryIsEmptyWhenNoServiceRegistered() {
        RestTestClient client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();

        client.get().uri("/eureka/apps").accept(MediaType.APPLICATION_JSON)
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.applications.application").isEmpty();
    }
}
