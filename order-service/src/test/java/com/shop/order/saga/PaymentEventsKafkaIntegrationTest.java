package com.shop.order.saga;

import com.shop.order.Order;
import com.shop.order.OrderNotFoundException;
import com.shop.order.OrderRepository;
import com.shop.order.OrderStatus;
import com.shop.order.TestcontainersConfiguration;
import com.shop.order.event.OutboxRepository;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.converter.ConversionException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.json.JsonContent;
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
import static org.mockito.Mockito.doThrow;

// order's listener as it runs in production: each event goes through the test Kafka, Spring's consumer, the JSON
// converter, the transaction and the error handler, and ends up in the orders table and in order's outbox (and from
// there, through the relay, in order's own topics), or in a dead letter topic. All of that happens on other threads,
// AFTER the test has sent the event, so the tests wait with Awaitility.
// The spy (below) gives this class a Spring context of its own: its own Postgres and Kafka, and the topics keep the
// messages of earlier tests, so every test uses its own orders
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class) // lets the test read what was logged
class PaymentEventsKafkaIntegrationTest {

    // Spring Boot's KafkaTemplate sends plain text: exactly the bytes payment-service sends
    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    // Spring Boot's factory for Kafka consumers (key and value as plain text): the test reads what order published
    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    OrderRepository orderRepository;

    @Autowired
    OutboxRepository outbox;

    // The real bean, wrapped so that a test can make one call fail: the database "away for a moment"
    @MockitoSpyBean
    PaymentOutcomes outcomes;

    // ...and the order tells the rest of the shop, keyed by its id. OrderPaid's eventId comes from payment's event
    // id, its occurredAt is the payment's
    @Test
    void aSuccessfulPaymentMakesTheOrderPaid() {
        Order order = orderRepository.save(waitingForPayment());
        UUID paymentEventId = UUID.randomUUID();

        send("payments.succeeded", order.getId(), paymentSucceededJson(paymentEventId, order.getId()));

        await().untilAsserted(() -> assertThat(statusOf(order)).isEqualTo(OrderStatus.PAID));
        List<ConsumerRecord<String, String>> published = publishedFor(order, "orders.paid");
        assertThat(new JsonContent(published.getFirst().value())).isLenientlyEqualTo("""
                {"eventId": "%s", "occurredAt": "2026-11-13T14:05:09Z", "orderId": %d, "customerId": "alice-id",
                 "customerEmail": "alice@example.com",
                 "items": [{"productId": 5, "productName": "Spring in Action", "unitPrice": 44.99, "quantity": 1}],
                 "total": 44.99}
                """.formatted(PaymentOutcomes.eventIdFor("order-paid", paymentEventId), order.getId()));
        assertThat(published.getFirst().headers().lastHeader("__TypeId__")).isNull();
    }

    @Test
    void aFailedPaymentCancelsTheOrder() {
        Order order = orderRepository.save(waitingForPayment());
        UUID paymentEventId = UUID.randomUUID();

        send("payments.failed", order.getId(), paymentFailedJson(paymentEventId, order.getId()));

        await().untilAsserted(() -> assertThat(statusOf(order)).isEqualTo(OrderStatus.CANCELLED));
        List<ConsumerRecord<String, String>> published = publishedFor(order, "orders.cancelled");
        assertThat(new JsonContent(published.getFirst().value())).isLenientlyEqualTo("""
                {"eventId": "%s", "occurredAt": "2026-11-13T14:36:00Z", "orderId": %d, "reason": "payment-expired"}
                """.formatted(PaymentOutcomes.eventIdFor("order-cancelled", paymentEventId), order.getId()));
    }

    // Kafka delivers at least once: the same event again finds the order already PAID, and nothing happens: no
    // second OrderPaid, and NOT a conflict for the dead letter topic
    @Test
    void theSameEventAgainChangesNothing(CapturedOutput log) {
        Order order = orderRepository.save(waitingForPayment());
        String event = paymentSucceededJson(UUID.randomUUID(), order.getId());

        send("payments.succeeded", order.getId(), event);
        send("payments.succeeded", order.getId(), event);

        await().untilAsserted(() -> assertThat(log.getOut())
                .contains("Order " + order.getId() + " is already PAID: PaymentSucceeded"));
        assertThat(statusOf(order)).isEqualTo(OrderStatus.PAID);
        assertThat(log.getOut()).doesNotContain("Order " + order.getId() + " cannot go from");
        assertThat(PublishedEvents.recorded(outbox, "orders.paid", order.getId())).hasSize(1);
    }

    // Three events that can never work, then a valid one right behind them: each bad one goes to its dead letter
    // topic unchanged (byte for byte), with where it came from and why it failed, and the valid one is still handled
    @Test
    void eventsThatCanNeverWorkGoToTheDeadLetterTopic() {
        Order cancelled = waitingForPayment();
        cancelled.cancel();
        Order savedCancelled = orderRepository.save(cancelled);
        Order waiting = orderRepository.save(waitingForPayment());
        long unknownOrderId = 999_999_999L;
        String unknownOrder = paymentSucceededJson(UUID.randomUUID(), unknownOrderId);
        String paidAfterCancelled = paymentSucceededJson(UUID.randomUUID(), savedCancelled.getId());
        String brokenKey = "broken-" + UUID.randomUUID();

        send("payments.succeeded", unknownOrderId, unknownOrder);
        send("payments.succeeded", savedCancelled.getId(), paidAfterCancelled);
        send("payments.failed", brokenKey, "{this is not json");
        send("payments.failed", waiting.getId(), paymentFailedJson(UUID.randomUUID(), waiting.getId()));

        await().untilAsserted(() -> assertThat(statusOf(waiting)).isEqualTo(OrderStatus.CANCELLED));
        Map<String, ConsumerRecord<String, String>> deadLetters =
                readDeadLetters(Long.toString(unknownOrderId), savedCancelled.getId().toString(), brokenKey);

        ConsumerRecord<String, String> notFound = deadLetters.get(Long.toString(unknownOrderId));
        assertThat(notFound.topic()).isEqualTo("payments.succeeded.order-service.DLT");
        assertThat(notFound.value()).isEqualTo(unknownOrder);
        assertThat(header(notFound, "kafka_dlt-original-topic")).isEqualTo("payments.succeeded");
        assertThat(header(notFound, "kafka_dlt-original-consumer-group")).isEqualTo("order-service");
        assertThat(header(notFound, "kafka_dlt-exception-cause-fqcn")).isEqualTo(OrderNotFoundException.class.getName());

        // Paid after it was cancelled: refused by the state machine, the order stays CANCELLED, nothing is published
        ConsumerRecord<String, String> conflict = deadLetters.get(savedCancelled.getId().toString());
        assertThat(conflict.value()).isEqualTo(paidAfterCancelled);
        assertThat(header(conflict, "kafka_dlt-exception-cause-fqcn")).isEqualTo(IllegalStateException.class.getName());
        assertThat(statusOf(savedCancelled)).isEqualTo(OrderStatus.CANCELLED);
        assertThat(PublishedEvents.recorded(outbox, "orders.paid", savedCancelled.getId())).isEmpty();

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

        send("payments.succeeded", order.getId(), paymentSucceededJson(UUID.randomUUID(), order.getId()));

        await().untilAsserted(() -> assertThat(statusOf(order)).isEqualTo(OrderStatus.PAID));
        assertThat(triesOf(log, order)).isEqualTo(2);
    }

    private void send(String topic, Object key, String json) {
        kafkaTemplate.send(topic, key.toString(), json).join(); // join: wait until Kafka has stored it
    }

    // The JSON payment-service sends (its PaymentSucceeded record), with the fields order does not read too
    private static String paymentSucceededJson(UUID eventId, long orderId) {
        return """
                {"eventId": "%s", "occurredAt": "2026-11-13T14:05:09Z", "orderId": %d, "paymentId": 7,
                 "amount": 44.99, "currency": "EUR"}""".formatted(eventId, orderId);
    }

    private static String paymentFailedJson(UUID eventId, long orderId) {
        return """
                {"eventId": "%s", "occurredAt": "2026-11-13T14:36:00Z", "orderId": %d, "reason": "expired"}"""
                .formatted(eventId, orderId);
    }

    // A placed order, waiting for its payment
    private static Order waitingForPayment() {
        Order order = new Order("alice-id", "alice@example.com", UUID.randomUUID());
        order.addItem(5, "Spring in Action", new BigDecimal("44.99"), 1);
        String sessionId = "cs_test_" + UUID.randomUUID();
        order.awaitPayment(sessionId, "https://checkout.stripe.com/c/pay/" + sessionId);
        return order;
    }

    private OrderStatus statusOf(Order order) {
        return orderRepository.findById(order.getId()).orElseThrow().getStatus();
    }

    // How often the listener started on this order's PaymentSucceeded: the first try, plus every retry
    private static long triesOf(CapturedOutput log, Order order) {
        return log.getOut().lines()
                .filter(line -> line.contains("Received PaymentSucceeded ") && line.endsWith(" for order " + order.getId()))
                .count();
    }

    // The order's one event in this topic, once the relay has sent it
    private List<ConsumerRecord<String, String>> publishedFor(Order order, String topic) {
        return await().until(() -> PublishedEvents.forOrder(consumerFactory, topic, order.getId()),
                published -> published.size() == 1);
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
