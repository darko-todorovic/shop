package com.shop.payment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static com.shop.payment.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;

// The whole service starts (database connection, Flyway, Hibernate, security), its management endpoints answer the
// right people, and nothing else is open yet
@IntegrationTest
class ActuatorIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    // UP only if the database answers too: health includes a check of the datasource
    @Test
    void anyoneMayAskWhetherPaymentIsRunning() {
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

    // Any other address is closed, whoever asks: without a token 401, with any token (even an admin's) 403
    @Test
    void everythingElseIsClosedForNow() {
        assertThat(mvc.get().uri("/payments")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/payments").with(user("bob-id", "admin"))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.post().uri("/internal/checkout-sessions").with(user("alice-id", "customer")))
                .hasStatus(HttpStatus.FORBIDDEN);
    }
}
