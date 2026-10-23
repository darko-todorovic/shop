package com.shop.order;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static com.shop.order.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;

// The whole service starts (database connection, Flyway, Hibernate, security), and its management endpoints
// answer the right people
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ActuatorIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    // UP only if the database answers too: health includes a check of the datasource
    @Test
    void anyoneMayAskWhetherOrderIsRunning() {
        assertThat(mvc.get().uri("/actuator/health"))
                .hasStatusOk()
                .bodyJson().extractingPath("$.status").isEqualTo("UP");
    }

    @Test
    void onlyAdminsMayRefreshTheSettings() {
        assertThat(mvc.post().uri("/actuator/refresh")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.post().uri("/actuator/refresh").with(user("alice-id", "customer")))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.post().uri("/actuator/refresh").with(user("bob-id", "admin"))).hasStatusOk();
    }
}
