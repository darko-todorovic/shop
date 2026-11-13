package com.shop.order.saga;

import com.shop.order.Order;
import com.shop.order.OrderNotFoundException;
import com.shop.order.OrderRepository;
import com.shop.order.OrderStatus;
import com.shop.order.TestcontainersConfiguration;
import com.shop.order.event.OrderEventNotPublishedException;
import com.shop.order.event.OrderEvents;
import com.shop.order.event.OrderPaid;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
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
import org.springframework.test.json.JsonContent;
import org.springframework.transaction.CannotCreateTransactionException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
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
// converter, the transaction and the error handler, and ends up in the orders table and in order's own topics, or in
// a dead letter topic. All of that happens on the listener's thread, AFTER the test has sent the event, so the tests
// wait with Awaitility until the order's status has changed. order's own event needs no waiting after that: it was
// confirmed by Kafka BEFORE the new status was committed.
// The spies (below) give this class a Spring context of its own: its own Postgres and Kafka, and the topics keep the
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

    // Spring Boot's factory for Kafka consumers (key and value as plain text): the test reads what order published
    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    OrderRepository orderRepository;

    // The real beans, wrapped so that a test can make one call fail: the database or Kafka "away for a moment"
    @MockitoSpyBean
    PaymentOutcomes outcomes;

    @MockitoSpyBean
    OrderEvents orderEvents;

    // ...and the order tells the rest of the shop, keyed by its id. OrderPaid's eventId comes from payment's event
    // id, its occurredAt is the payment's
    @Test
    void aSuccessfulPaymentMakesTheOrderPaid() {
        Order order = orderRepository.save(waitingForPayment());
        UUID paymentEventId = UUID.randomUUID();

        send("payments.succeeded", order.getId(), paymentSucceededJson(paymentEventId, order.getId()));

        await().untilAsserted(() -> assertThat(statusOf(order)).isEqualTo(OrderStatus.PAID));
        List<ConsumerRecord<String, String>> published = publishedFor(order, "orders.paid");
        assertThat(published).hasSize(1);
        assertThat(new JsonContent(published.getFirst().value())).isLenientlyEqualTo("""
                {"eventId": "%s", "occurredAt": "2026-11-13T14:05:09Z", "orderId": %d, "customerId": "alice-id",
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
        assertThat(published).hasSize(1);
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
        assertThat(publishedFor(order, "orders.paid")).hasSize(1);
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
        assertThat(publishedFor(savedCancelled, "orders.paid")).isEmpty();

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

    // The first OrderPaid is not confirmed by Kafka: the transaction is rolled back, so the order is NOT left PAID
    // without its event. The payment event is tried again, and then the order becomes PAID and its event is published,
    // once. If PAID had been committed on the first try, the second would find it "already PAID", and OrderPaid would
    // never be published
    @Test
    void whenKafkaDoesNotConfirmOrderPaidThePaymentEventIsRetried(CapturedOutput log) {
        Order order = orderRepository.save(waitingForPayment());
        doThrow(new OrderEventNotPublishedException("orders.paid for order " + order.getId() + " not confirmed", null))
                .doCallRealMethod()
                .when(orderEvents).publishAndWait(
                        ArgumentMatchers.<OrderPaid>argThat(event -> event.orderId().equals(order.getId())));

        send("payments.succeeded", order.getId(), paymentSucceededJson(UUID.randomUUID(), order.getId()));

        await().untilAsserted(() -> assertThat(statusOf(order)).isEqualTo(OrderStatus.PAID));
        assertThat(triesOf(log, order)).isEqualTo(2);
        assertThat(publishedFor(order, "orders.paid")).hasSize(1);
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
        Order order = new Order("alice-id", UUID.randomUUID());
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

    // The events order published to this topic for this order. The topic is read from its beginning up to its
    // current end (as payment's tests do)
    private List<ConsumerRecord<String, String>> publishedFor(Order order, String topic) {
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), null)) {
            List<TopicPartition> partitions = consumer.partitionsFor(topic).stream()
                    .map(partition -> new TopicPartition(topic, partition.partition()))
                    .toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
            List<ConsumerRecord<String, String>> read = new ArrayList<>();
            while (partitions.stream().anyMatch(partition -> consumer.position(partition) < end.get(partition))) {
                consumer.poll(Duration.ofMillis(200)).forEach(read::add);
            }
            return read.stream().filter(record -> record.key().equals(order.getId().toString())).toList();
        }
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
