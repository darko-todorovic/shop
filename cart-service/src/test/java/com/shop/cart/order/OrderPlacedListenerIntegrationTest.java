package com.shop.cart.order;

import com.shop.cart.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// What an OrderPlaced event does to the customer's cart in a real Redis. The listener method is called directly
// with an event, as Spring calls it after converting a message's JSON; reading real messages from Kafka (and the
// dead letter topic) is tested in step 7.5. The carts are written straight into Redis (HSET), so no catalog is needed.
// The same annotations as ActuatorIntegrationTest, so both share one Spring context and one set of containers
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class) // lets the test read what was logged
class OrderPlacedListenerIntegrationTest {

    private static final String ALICES_CART = "cart:alice-id";

    @Autowired
    OrderPlacedListener listener;

    @Autowired
    StringRedisTemplate redis;

    @BeforeEach
    void setUp() {
        redis.delete(ALICES_CART);
    }

    @Test
    void onlyTheOrderedProductsLeaveTheCart(CapturedOutput log) {
        // Products 5 and 6 were ordered; product 7 was put into the cart after checking out
        redis.opsForHash().putAll(ALICES_CART, Map.of("5", "3", "6", "1", "7", "2"));

        listener.onOrderPlaced(orderPlaced(42L, 5L, 6L), 2, 7L);

        assertThat(redis.opsForHash().entries(ALICES_CART)).isEqualTo(Map.of("7", "2"));
        assertThat(log).contains("Removed products [5, 6] of order 42 from the cart of customer alice-id");
    }

    @Test
    void whenEverythingWasOrderedTheCartIsGone() {
        redis.opsForHash().putAll(ALICES_CART, Map.of("5", "3", "6", "1"));

        listener.onOrderPlaced(orderPlaced(42L, 5L, 6L), 2, 7L);

        assertThat(redis.hasKey(ALICES_CART)).isFalse();
    }

    // Kafka can deliver a message more than once: the second time there is nothing left to remove
    @Test
    void theSameEventTwiceRemovesNothingMore() {
        redis.opsForHash().putAll(ALICES_CART, Map.of("5", "3", "7", "2"));
        OrderPlaced event = orderPlaced(42L, 5L);

        listener.onOrderPlaced(event, 2, 7L);
        listener.onOrderPlaced(event, 2, 7L);

        assertThat(redis.opsForHash().entries(ALICES_CART)).isEqualTo(Map.of("7", "2"));
    }

    private static OrderPlaced orderPlaced(Long orderId, Long... productIds) {
        List<OrderPlaced.Item> items = Arrays.stream(productIds).map(OrderPlaced.Item::new).toList();
        return new OrderPlaced(orderId, "alice-id", items);
    }
}
