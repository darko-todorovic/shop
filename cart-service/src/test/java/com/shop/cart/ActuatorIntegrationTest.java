package com.shop.cart;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.time.Duration;
import java.util.Map;
import java.util.Set;

import static com.shop.cart.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;

// The management endpoints from Actuator: who may call them, and what a refresh does to CartProperties
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class) // /actuator/health also checks Redis
class ActuatorIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    ConfigurableEnvironment environment;

    @Autowired
    ApplicationEventPublisher events;

    @Autowired
    CartProperties properties;

    @Test
    void anyoneMayAskWhetherCartIsRunning() {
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

    // After fetching the new settings, a refresh announces the changed keys (EnvironmentChangeEvent), and Spring Cloud
    // puts the new values into every @ConfigurationProperties object. This test does the same with a value of its
    // own instead of changing config-repo/. It would fail if CartProperties were a record: records cannot change
    @Test
    void aRefreshPutsNewValuesIntoCartProperties() {
        assertThat(properties.getTimeToLive()).isEqualTo(Duration.ofDays(7));

        MapPropertySource newValue = new MapPropertySource("new-value", Map.of("cart.time-to-live", "1h"));
        environment.getPropertySources().addFirst(newValue);
        try {
            events.publishEvent(new EnvironmentChangeEvent(Set.of("cart.time-to-live")));

            assertThat(properties.getTimeToLive()).isEqualTo(Duration.ofHours(1));
        } finally {
            // Put everything back: later tests in this Spring context must see 7 days again
            environment.getPropertySources().remove("new-value");
            events.publishEvent(new EnvironmentChangeEvent(Set.of("cart.time-to-live")));
        }
        assertThat(properties.getTimeToLive()).isEqualTo(Duration.ofDays(7));
    }
}
