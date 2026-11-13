package com.shop.order.saga;

import com.shop.order.Order;
import com.shop.order.OrderNotFoundException;
import com.shop.order.OrderRepository;
import com.shop.order.OrderStatus;
import com.shop.order.TestcontainersConfiguration;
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
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.converter.ConversionException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.CannotCreateTransactionException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

// order's listener as it runs in production: each event goes through the test Kafka, Spring's consumer, the JSON
// converter, the transaction and the error handler, and ends up in the orders table or in a dead letter topic. All of
// that happens on the listener's thread, AFTER the test has sent the event, so every check waits with Awaitility.
// The spy (below) gives this class a Spring context of its own: its own Postgres and Kafka, and the topics keep the
// messages of earlier tests, so every test uses its own orders
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class) // lets the test read what was logged
class PaymentEventsKafkaIntegrationTest {

    // order's own KafkaTemplate writes JSON, which would wrap the test's JSON text in quotes. The dead letters'
    // template sends text exactly as given: the same bytes payment-service sends
    @Autowired
    @Qualifier("deadLetterTemplate")
    KafkaTemplate<String, Object> kafkaTemplate;

    // Spring Boot's factory for Kafka consumers (key and value as plain text): the test reads the dead letter topics
    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    OrderRepository orderRepository;

    // The real PaymentOutcomes, wrapped so that a test can make one call fail (the database "away for a moment")
    @MockitoSpyBean
    PaymentOutcomes outcomes;

    @Test
    void aSuccessfulPaymentMakesTheOrderPaid() {
        Order order = orderRepository.save(waitingForPayment());

        send("payments.succeeded", order.getId(), paymentSucceededJson(order.getId()));

        await().untilAsserted(() -> assertThat(statusOf(order)).isEqualTo(OrderStatus.PAID));
    }

    @Test
    void aFailedPaymentCancelsTheOrder() {
        Order order = orderRepository.save(waitingForPayment());

        send("payments.failed", order.getId(), paymentFailedJson(order.getId()));

        await().untilAsserted(() -> assertThat(statusOf(order)).isEqualTo(OrderStatus.CANCELLED));
    }

    // Kafka delivers at least once: the same event again finds the order already PAID, and nothing happens. It is
    // NOT a conflict for the dead letter topic
    @Test
    void theSameEventAgainChangesNothing(CapturedOutput log) {
        Order order = orderRepository.save(waitingForPayment());
        String event = paymentSucceededJson(order.getId());

        send("payments.succeeded", order.getId(), event);
        send("payments.succeeded", order.getId(), event);

        await().untilAsserted(() -> assertThat(log.getOut())
                .contains("Order " + order.getId() + " is already PAID: PaymentSucceeded"));
        assertThat(statusOf(order)).isEqualTo(OrderStatus.PAID);
        assertThat(log.getOut()).doesNotContain("Order " + order.getId() + " cannot go from");
    }

    // Three events that can never work, then a valid one right behind them: each bad one goes to its dead letter
    // topic unchanged (byte for byte), with where it came from and why it failed, and the valid one is still handled
    @Test
    void eventsThatCanNeverWorkGoToTheDeadLetterTopic() {
        Order cancelled = waitingForPayment();
        cancelled.cancel();
        cancelled = orderRepository.save(cancelled);
        Order waiting = orderRepository.save(waitingForPayment());
        long unknownOrderId = 999_999_999L;
        String unknownOrder = paymentSucceededJson(unknownOrderId);
        String paidAfterCancelled = paymentSucceededJson(cancelled.getId());
        String brokenKey = "broken-" + UUID.randomUUID();

        send("payments.succeeded", unknownOrderId, unknownOrder);
        send("payments.succeeded", cancelled.getId(), paidAfterCancelled);
        send("payments.failed", brokenKey, "{this is not json");
        send("payments.failed", waiting.getId(), paymentFailedJson(waiting.getId()));

        await().untilAsserted(() -> assertThat(statusOf(waiting)).isEqualTo(OrderStatus.CANCELLED));
        Map<String, ConsumerRecord<String, String>> deadLetters =
                readDeadLetters(Long.toString(unknownOrderId), cancelled.getId().toString(), brokenKey);

        ConsumerRecord<String, String> notFound = deadLetters.get(Long.toString(unknownOrderId));
        assertThat(notFound.topic()).isEqualTo("payments.succeeded.order-service.DLT");
        assertThat(notFound.value()).isEqualTo(unknownOrder);
        assertThat(header(notFound, "kafka_dlt-original-topic")).isEqualTo("payments.succeeded");
        assertThat(header(notFound, "kafka_dlt-original-consumer-group")).isEqualTo("order-service");
        assertThat(header(notFound, "kafka_dlt-exception-cause-fqcn")).isEqualTo(OrderNotFoundException.class.getName());

        // Paid after it was cancelled: refused by the state machine, the order stays CANCELLED
        ConsumerRecord<String, String> conflict = deadLetters.get(cancelled.getId().toString());
        assertThat(conflict.value()).isEqualTo(paidAfterCancelled);
        assertThat(header(conflict, "kafka_dlt-exception-cause-fqcn")).isEqualTo(IllegalStateException.class.getName());
        assertThat(statusOf(cancelled)).isEqualTo(OrderStatus.CANCELLED);

        ConsumerRecord<String, String> broken = deadLetters.get(brokenKey);
        assertThat(broken.topic()).isEqualTo("payments.failed.order-service.DLT");
        assertThat(broken.value()).isEqualTo("{this is not json");
        assertThat(header(broken, "kafka_dlt-exception-cause-fqcn")).isEqualTo(ConversionException.class.getName());
    }

    // The first try fails as if the database could not be reached; the error handler pauses (1 s) and tries again,
    // and the second try works. Only this order's event fails, the spy lets every other call through
    @Test
    void whenTheDatabaseIsAwayForAMomentTheEventIsRetried(CapturedOutput log) {
        Order order = orderRepository.save(waitingForPayment());
        doThrow(new CannotCreateTransactionException("Could not open JPA EntityManager for transaction"))
                .doCallRealMethod()
                .when(outcomes).succeeded(argThat(event -> event.orderId().equals(order.getId())));

        send("payments.succeeded", order.getId(), paymentSucceededJson(order.getId()));

        await().untilAsserted(() -> assertThat(statusOf(order)).isEqualTo(OrderStatus.PAID));
        assertThat(log.getOut().lines()
                .filter(line -> line.contains("Received PaymentSucceeded ") && line.endsWith(" for order " + order.getId()))
                .count()).isEqualTo(2);
    }

    private void send(String topic, Object key, String json) {
        kafkaTemplate.send(topic, key.toString(), json).join(); // join: wait until Kafka has stored it
    }

    // The JSON payment-service sends (its PaymentSucceeded record), with the fields order does not read too
    private static String paymentSucceededJson(long orderId) {
        return """
                {"eventId": "%s", "occurredAt": "2026-11-13T14:05:09Z", "orderId": %d, "paymentId": 7,
                 "amount": 44.99, "currency": "eur"}""".formatted(UUID.randomUUID(), orderId);
    }

    private static String paymentFailedJson(long orderId) {
        return """
                {"eventId": "%s", "occurredAt": "2026-11-13T14:36:00Z", "orderId": %d, "reason": "expired"}"""
                .formatted(UUID.randomUUID(), orderId);
    }

    // A placed order, waiting for its payment
    private static Order waitingForPayment() {
        Order order = new Order("alice-id", UUID.randomUUID());
        order.addItem(5, "Spring in Action", new BigDecimal("44.99"), 1);
        String sessionId = "cs_test_" + UUID.randomUUID();
        order.awaitPayment(sessionId, "https://checkout.stripe.com/c/pay/" + sessionId);
        return order;
    }

    private OrderStatus statusOf(Order order) {
        return orderRepository.findById(order.getId()).orElseThrow().getStatus();
    }

    // The messages with these keys, read from both dead letter topics. A new consumer group with "earliest" reads the
    // topics from their start; Awaitility polls until all of them are there
    private Map<String, ConsumerRecord<String, String>> readDeadLetters(String... keys) {
        Properties fromTheStart = new Properties();
        fromTheStart.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> consumer =
                     consumerFactory.createConsumer("test-" + UUID.randomUUID(), null, null, fromTheStart)) {
            consumer.subscribe(List.of("payments.succeeded.order-service.DLT", "payments.failed.order-service.DLT"));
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
}
