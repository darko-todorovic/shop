package com.shop.catalog.reservation;

import com.shop.catalog.TestcontainersConfiguration;
import com.shop.catalog.category.Category;
import com.shop.catalog.category.CategoryRepository;
import com.shop.catalog.product.Product;
import com.shop.catalog.product.ProductRepository;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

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
import static org.mockito.Mockito.doThrow;

// catalog's listener as it runs in production: order's JSON goes through the test Kafka, Spring's consumer, the
// converter, the transaction and the error handler, and ends up in the reservations and the stock, or in a dead
// letter topic. The listener works on its own thread, so the tests wait with Awaitility.
// The spy gives this class a Spring context of its own (its own Postgres, Redis and Kafka); every test uses its own
// order ids and its own product
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class) // lets the test read what was logged
class OrderOutcomeKafkaIntegrationTest {

    // Spring Boot's KafkaTemplate sends plain text: exactly the bytes order-service sends
    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;

    // Spring Boot's factory for Kafka consumers (key and value as plain text): the test reads the dead letter topics
    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    StockReservationRepository reservationRepository;

    // The real service, wrapped so that a test can make one call fail (a checkout changed the product meanwhile)
    @MockitoSpyBean
    StockReservationService reservations;

    private Product cleanCode;

    // A Clean Code book with 10 in stock, for this test alone
    @BeforeEach
    void setUp() {
        Category books = categoryRepository.save(new Category("Books " + UUID.randomUUID()));
        cleanCode = productRepository.save(new Product("Clean Code", null, new BigDecimal("39.90"), 10, books));
    }

    @Test
    void aPaidOrderConfirmsItsReservations() {
        reserve(101, 2);

        send("orders.paid", 101, orderPaidJson(101));

        await().untilAsserted(() -> assertThat(statusesOf(101)).containsOnly(ReservationStatus.CONFIRMED));
        assertThat(stockOf(cleanCode)).isEqualTo(8);
    }

    @Test
    void aCancelledOrderGivesItsStockBack() {
        reserve(102, 2);

        send("orders.cancelled", 102, orderCancelledJson(102));

        await().untilAsserted(() -> assertThat(statusesOf(102)).containsOnly(ReservationStatus.RELEASED));
        assertThat(stockOf(cleanCode)).isEqualTo(10);
    }

    // The same event twice (Kafka's at-least-once delivery, or order's outbox sending it again): its id is in
    // processed_event after the first time (step 10.3), so the stock comes back once, not twice
    @Test
    void theSameEventTwiceGivesTheStockBackOnce(CapturedOutput log) {
        reserve(107, 2);
        UUID eventId = UUID.randomUUID();

        send("orders.cancelled", 107, orderCancelledJson(eventId, 107));
        send("orders.cancelled", 107, orderCancelledJson(eventId, 107));

        await().untilAsserted(() -> assertThat(log.getOut())
                .contains("OrderCancelled " + eventId + " for order 107 was already handled"));
        assertThat(statusesOf(107)).containsOnly(ReservationStatus.RELEASED);
        assertThat(stockOf(cleanCode)).isEqualTo(10);
    }

    // Three events that can never work, then a valid one right behind them in the same topic
    @Test
    void eventsThatCanNeverWorkGoToTheDeadLetterTopic() {
        reserve(104, 1);
        reservations.release(104);
        reserve(105, 3);
        String paidWithoutReservations = orderPaidJson(103);
        String paidAfterCancelled = orderPaidJson(104);
        String brokenKey = "broken-" + UUID.randomUUID();

        send("orders.paid", 103, paidWithoutReservations);
        send("orders.paid", 104, paidAfterCancelled);
        send("orders.cancelled", brokenKey, "{this is not json");
        send("orders.cancelled", 105, orderCancelledJson(105));

        await().untilAsserted(() -> assertThat(statusesOf(105)).containsOnly(ReservationStatus.RELEASED));
        Map<String, ConsumerRecord<String, String>> deadLetters = readDeadLetters("103", "104", brokenKey);

        ConsumerRecord<String, String> noReservations = deadLetters.get("103");
        assertThat(noReservations.topic()).isEqualTo("orders.paid.catalog-service.DLT");
        assertThat(noReservations.value()).isEqualTo(paidWithoutReservations);
        assertThat(header(noReservations, "kafka_dlt-original-consumer-group")).isEqualTo("catalog-service");
        assertThat(header(noReservations, "kafka_dlt-exception-message"))
                .contains("Order 103 was paid, but has no stock reservations");

        // Paid after its stock went back: refused, the reservation stays RELEASED and the stock is not taken again
        ConsumerRecord<String, String> conflict = deadLetters.get("104");
        assertThat(conflict.value()).isEqualTo(paidAfterCancelled);
        assertThat(header(conflict, "kafka_dlt-exception-message")).contains("cannot go from RELEASED to CONFIRMED");
        assertThat(statusesOf(104)).containsOnly(ReservationStatus.RELEASED);

        ConsumerRecord<String, String> broken = deadLetters.get(brokenKey);
        assertThat(broken.topic()).isEqualTo("orders.cancelled.catalog-service.DLT");
        assertThat(broken.value()).isEqualTo("{this is not json");
        assertThat(header(broken, "kafka_dlt-exception-cause-fqcn")).isEqualTo(ConversionException.class.getName());

        assertThat(stockOf(cleanCode)).isEqualTo(10); // 104's piece came back once, 105's three came back
    }

    // A checkout reserved the same product while the release was running: the release's UPDATE finds a newer version
    // of the product and fails. The error handler pauses and tries again, and the second try reads the new stock.
    // The failed first try is rolled back completely, the event's id in processed_event included: otherwise the second
    // try would be skipped as "already handled" (step 10.3), and the stock would never come back
    @Test
    void aReleaseThatCollidesWithACheckoutIsRetried(CapturedOutput log) {
        reserve(106, 4);
        doThrow(new ObjectOptimisticLockingFailureException(Product.class, cleanCode.getId()))
                .doCallRealMethod()
                .when(reservations).release(106);

        send("orders.cancelled", 106, orderCancelledJson(106));

        await().untilAsserted(() -> assertThat(statusesOf(106)).containsOnly(ReservationStatus.RELEASED));
        assertThat(log.getOut().lines().filter(line -> line.contains("Received OrderCancelled ")
                && line.contains(" for order 106 ")).count()).isEqualTo(2);
        assertThat(stockOf(cleanCode)).isEqualTo(10);
    }

    // What checkout does in order-service: reserve this many Clean Code books for the order
    private void reserve(long orderId, int quantity) {
        reservations.reserve(new ReservationRequest(orderId,
                List.of(new ReservationRequest.Item(cleanCode.getId(), quantity))));
    }

    private void send(String topic, Object key, String json) {
        kafkaTemplate.send(topic, key.toString(), json).join(); // join: wait until Kafka has stored it
    }

    // The JSON order-service sends (its OrderPaid record), with the fields catalog does not read too
    private String orderPaidJson(long orderId) {
        return """
                {"eventId": "%s", "occurredAt": "2026-11-13T14:05:09Z", "orderId": %d, "customerId": "alice-id",
                 "items": [{"productId": %d, "productName": "Clean Code", "unitPrice": 39.90, "quantity": 2}],
                 "total": 79.80}""".formatted(UUID.randomUUID(), orderId, cleanCode.getId());
    }

    private static String orderCancelledJson(long orderId) {
        return orderCancelledJson(UUID.randomUUID(), orderId);
    }

    private static String orderCancelledJson(UUID eventId, long orderId) {
        return """
                {"eventId": "%s", "occurredAt": "2026-11-13T14:36:00Z", "orderId": %d, "reason": "payment-expired"}"""
                .formatted(eventId, orderId);
    }

    private List<ReservationStatus> statusesOf(long orderId) {
        return reservationRepository.findByOrderIdOrderById(orderId).stream().map(StockReservation::getStatus).toList();
    }

    private int stockOf(Product product) {
        return productRepository.findById(product.getId()).orElseThrow().getStock();
    }

    // The messages with these keys, read from both dead letter topics from their start
    private Map<String, ConsumerRecord<String, String>> readDeadLetters(String... keys) {
        Properties fromTheStart = new Properties();
        fromTheStart.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> consumer =
                     consumerFactory.createConsumer("test-" + UUID.randomUUID(), null, null, fromTheStart)) {
            consumer.subscribe(List.of("orders.paid.catalog-service.DLT", "orders.cancelled.catalog-service.DLT"));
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
