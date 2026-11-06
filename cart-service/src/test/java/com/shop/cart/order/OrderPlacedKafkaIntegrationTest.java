package com.shop.cart.order;

import com.shop.cart.TestcontainersConfiguration;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.converter.ConversionException;
import org.springframework.messaging.handler.annotation.support.MethodArgumentNotValidException;
import org.testcontainers.containers.GenericContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// cart's listener as it runs in production: each message goes through the test Kafka, Spring's consumer, the JSON
// converter and the error handler, and ends up in Redis or in the dead letter topic. All of that happens on the
// listener's own thread, AFTER the test has sent its message, so every check waits with Awaitility until it holds.
// The same annotations as ActuatorIntegrationTest and OrderPlacedListenerIntegrationTest, so all three share one
// Spring context: one Redis, one Kafka and one running listener.
// The topics keep the messages of earlier tests, so every test uses its own customer and its own keys
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class) // lets the test read what was logged
class OrderPlacedKafkaIntegrationTest {

    private static final String DEAD_LETTER_TOPIC = "orders.placed.cart-service.DLT";

    // Spring Boot's KafkaTemplate sends plain text (String serializer): exactly the bytes another service would send
    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    // Spring Boot's factory for Kafka consumers (key and value as plain text): the test reads the dead letter topic
    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    StringRedisTemplate redis;

    // The Redis container from TestcontainersConfiguration, so a test can pause it (the Kafka container is a
    // GenericContainer too, hence the bean name)
    @Autowired
    @Qualifier("redis")
    GenericContainer<?> redisContainer;

    private final String customer = "customer-" + UUID.randomUUID();
    private final String cart = "cart:" + customer;

    @Test
    void ordersJsonTakesTheOrderedProductsOutOfTheCart() {
        redis.opsForHash().putAll(cart, Map.of("5", "3", "6", "1", "7", "2"));

        send("7501", orderPlacedJson(7501, 5, 6));

        await().untilAsserted(() -> assertThat(redis.opsForHash().entries(cart)).isEqualTo(Map.of("7", "2")));
    }

    // Two poison pills, then a valid message right behind them in the same partition
    @Test
    void messagesThatCanNeverWorkGoToTheDeadLetterTopic() {
        redis.opsForHash().putAll(cart, Map.of("5", "3"));
        String brokenKey = "broken-" + UUID.randomUUID();
        String emptyKey = "empty-" + UUID.randomUUID();

        send(brokenKey, "{this is not json");
        send(emptyKey, null);
        send("7502", orderPlacedJson(7502, 5));

        // The valid message was handled: the two before it did not block the partition
        await().untilAsserted(() -> assertThat(redis.hasKey(cart)).isFalse());
        // Both bad ones are in the dead letter topic: unchanged, with where they came from and why they failed
        Map<String, ConsumerRecord<String, String>> deadLetters = readDeadLetters(brokenKey, emptyKey);
        ConsumerRecord<String, String> broken = deadLetters.get(brokenKey);
        assertThat(broken.value()).isEqualTo("{this is not json");
        assertThat(header(broken, "kafka_dlt-original-topic")).isEqualTo("orders.placed");
        assertThat(header(broken, "kafka_dlt-original-consumer-group")).isEqualTo("cart-service");
        assertThat(header(broken, "kafka_dlt-exception-cause-fqcn")).isEqualTo(ConversionException.class.getName());
        ConsumerRecord<String, String> empty = deadLetters.get(emptyKey);
        assertThat(empty.value()).isNull();
        assertThat(header(empty, "kafka_dlt-exception-cause-fqcn"))
                .isEqualTo(MethodArgumentNotValidException.class.getName());
    }

    // Redis not answering is temporary: the error handler pauses and tries again, and once Redis is back the event
    // is handled. Redis is released right after the second try, so the test takes about 4 seconds
    @Test
    void whenRedisIsAwayForAMomentTheEventIsRetried(CapturedOutput log) {
        redis.opsForHash().putAll(cart, Map.of("5", "3"));

        pauseRedis(true);
        try {
            send("7503", orderPlacedJson(7503, 5));
            await().untilAsserted(() -> assertThat(triesOf(log, 7503)).isGreaterThanOrEqualTo(2));
        } finally {
            pauseRedis(false);
        }

        await().untilAsserted(() -> assertThat(redis.hasKey(cart)).isFalse());
    }

    private void send(String key, String value) {
        kafkaTemplate.send("orders.placed", key, value).join(); // join: wait until Kafka has stored it
    }

    // The JSON order-service sends, with the fields cart does not read (eventId, occurredAt, quantity) too
    private String orderPlacedJson(long orderId, long... productIds) {
        String items = Arrays.stream(productIds)
                .mapToObj(id -> """
                        {"productId": %d, "quantity": 1}""".formatted(id))
                .collect(Collectors.joining(", "));
        return """
                {"eventId": "%s", "occurredAt": "2026-11-06T10:15:30.123456Z", "orderId": %d, "customerId": "%s",
                 "items": [%s]}""".formatted(UUID.randomUUID(), orderId, customer, items);
    }

    // The messages with these keys, read from the dead letter topic. A new consumer group with "earliest" reads the
    // topic from its start; Awaitility polls until all of them are there
    private Map<String, ConsumerRecord<String, String>> readDeadLetters(String... keys) {
        Properties fromTheStart = new Properties();
        fromTheStart.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> consumer =
                     consumerFactory.createConsumer("test-" + UUID.randomUUID(), null, null, fromTheStart)) {
            consumer.subscribe(List.of(DEAD_LETTER_TOPIC));
            Map<String, ConsumerRecord<String, String>> read = new HashMap<>();
            await().untilAsserted(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(record -> read.put(record.key(), record));
                assertThat(read).containsKeys(keys);
            });
            return read;
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    // How often the listener started on this order: the first try, plus every retry
    private static long triesOf(CapturedOutput log, long orderId) {
        return log.getOut().lines().filter(line -> line.contains("Received OrderPlaced for order " + orderId + " ")).count();
    }

    // "docker pause": Redis stops answering (cart's commands time out after 500 ms) but keeps its data
    private void pauseRedis(boolean pause) {
        var docker = redisContainer.getDockerClient();
        if (pause) {
            docker.pauseContainerCmd(redisContainer.getContainerId()).exec();
        } else {
            docker.unpauseContainerCmd(redisContainer.getContainerId()).exec();
        }
    }
}
