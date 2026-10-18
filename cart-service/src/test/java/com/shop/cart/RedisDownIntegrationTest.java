package com.shop.cart;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static com.shop.cart.TestTokens.user;
import static org.assertj.core.api.Assertions.assertThat;

// Redis is the cart's storage, so without it the answer must be a clean 503, not a 500.
// CartControllerTest checks the mapping with a mocked exception; this test checks that the REAL exception from the
// Redis client is one GlobalExceptionHandler knows. No containers: the service is pointed at port 1, where nothing
// listens, so every Redis connection is refused at once
@SpringBootTest(properties = "spring.data.redis.port=1")
@AutoConfigureMockMvc
class RedisDownIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    @Test
    void withoutRedisTheCartIsA503() {
        assertThat(mvc.get().uri("/cart").with(user("alice-id", "customer")))
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.detail")
                .isEqualTo("The cart is temporarily unavailable, please try again later");
    }
}
