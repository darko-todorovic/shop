package com.shop.cart.order;

import com.shop.cart.TestcontainersConfiguration;
import org.apache.kafka.clients.consumer.ConsumerRecord;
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
import static org.assertj.core.api.Assertions.assertThatCode;

// What an OrderPlaced event does to the customer's cart in a real Redis. The listener method is called directly
// with a ConsumerRecord, the object Spring hands it for a message from Kafka; reading real messages from Kafka is
// tested in step 7.5. The carts are written straight into Redis (HSET), so no catalog is needed.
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

        listener.onOrderPlaced(orderPlaced(42L, 5L, 6L));

        assertThat(redis.opsForHash().entries(ALICES_CART)).isEqualTo(Map.of("7", "2"));
        assertThat(log).contains("Removed products [5, 6] of order 42 from the cart of customer alice-id");
    }

    @Test
    void whenEverythingWasOrderedTheCartIsGone() {
        redis.opsForHash().putAll(ALICES_CART, Map.of("5", "3", "6", "1"));

        listener.onOrderPlaced(orderPlaced(42L, 5L, 6L));

        assertThat(redis.hasKey(ALICES_CART)).isFalse();
    }

    // Kafka can deliver a message more than once: the second time there is nothing left to remove
    @Test
    void theSameEventTwiceRemovesNothingMore() {
        redis.opsForHash().putAll(ALICES_CART, Map.of("5", "3", "7", "2"));
        ConsumerRecord<String, OrderPlaced> record = orderPlaced(42L, 5L);

        listener.onOrderPlaced(record);
        listener.onOrderPlaced(record);

        assertThat(redis.opsForHash().entries(ALICES_CART)).isEqualTo(Map.of("7", "2"));
    }

    // What Kafka UI sends when the value field is left empty: a key, and no value at all
    @Test
    void aMessageWithoutAValueIsSkipped(CapturedOutput log) {
        redis.opsForHash().putAll(ALICES_CART, Map.of("5", "3"));

        assertThatCode(() -> listener.onOrderPlaced(new ConsumerRecord<>("orders.placed", 0, 0L, "999", null)))
                .doesNotThrowAnyException();

        assertThat(log).contains("Skipped a message without a value in partition 0, offset 0");
        assertThat(redis.opsForHash().entries(ALICES_CART)).isEqualTo(Map.of("5", "3"));
    }

    // The message as Spring would hand it over: topic, partition, offset, key (the order's id) and the event
    private static ConsumerRecord<String, OrderPlaced> orderPlaced(Long orderId, Long... productIds) {
        List<OrderPlaced.Item> items = Arrays.stream(productIds).map(OrderPlaced.Item::new).toList();
        return new ConsumerRecord<>("orders.placed", 2, 7L, orderId.toString(),
                new OrderPlaced(orderId, "alice-id", items));
    }
}
