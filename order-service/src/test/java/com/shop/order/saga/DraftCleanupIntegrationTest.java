package com.shop.order.saga;

import com.shop.order.Order;
import com.shop.order.OrderRepository;
import com.shop.order.OrderStatus;
import com.shop.order.TestcontainersConfiguration;
import com.shop.order.event.OutboxRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.json.JsonContent;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// The clean-up job against real Postgres and Kafka. Its timer is off in tests, so each test runs the job itself, once,
// and checks the result right after (the event in Kafka: once the relay has sent it). Drafts are made "old" by moving
// their created_at back. The same annotations and spy as PaymentEventsKafkaIntegrationTest: one shared Spring context
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class DraftCleanupIntegrationTest {

    @Autowired
    DraftCleanup cleanup;

    @Autowired
    OrderRepository orderRepository;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Autowired
    OutboxRepository outbox;

    @MockitoSpyBean
    PaymentOutcomes outcomes;

    @Test
    void aDraftNobodyFinishedIsCancelledAndCatalogIsTold() {
        Order draft = draftFromMinutesAgo(6);

        cleanup.cancelAbandonedDrafts();

        assertThat(statusOf(draft)).isEqualTo(OrderStatus.CANCELLED);
        List<ConsumerRecord<String, String>> published = await().until(
                () -> PublishedEvents.forOrder(consumerFactory, "orders.cancelled", draft.getId()),
                inKafka -> inKafka.size() == 1);
        assertThat(new JsonContent(published.getFirst().value())).isLenientlyEqualTo("""
                {"eventId": "%s", "orderId": %d, "reason": "abandoned"}
                """.formatted(DraftCleanup.eventIdFor(draft.getId()), draft.getId()));
    }

    // A draft whose checkout may still be running, and a placed order (it waits for its payment, however old)
    @Test
    void recentDraftsAndPlacedOrdersAreLeftAlone() {
        Order recentDraft = draftFromMinutesAgo(1);
        Order placed = draftFromMinutesAgo(10);
        placed.awaitPayment("cs_test_" + UUID.randomUUID(), "https://checkout.stripe.com/c/pay/cs_test_placed");
        orderRepository.save(placed);

        cleanup.cancelAbandonedDrafts();

        assertThat(statusOf(recentDraft)).isEqualTo(OrderStatus.NEW);
        assertThat(statusOf(placed)).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(PublishedEvents.recorded(outbox, "orders.cancelled", recentDraft.getId())).isEmpty();
        assertThat(PublishedEvents.recorded(outbox, "orders.cancelled", placed.getId())).isEmpty();
    }

    // A draft as checkout saves it in step 2, created this many minutes ago
    private Order draftFromMinutesAgo(int minutes) {
        Order draft = new Order("alice-id", "alice@example.com", UUID.randomUUID());
        draft.addItem(5, "Spring in Action", new BigDecimal("44.99"), 1);
        Order saved = orderRepository.save(draft);
        jdbc.sql("update orders set created_at = now() - make_interval(mins => ?) where id = ?")
                .params(minutes, saved.getId()).update();
        return orderRepository.findById(saved.getId()).orElseThrow();
    }

    private OrderStatus statusOf(Order order) {
        return orderRepository.findById(order.getId()).orElseThrow().getStatus();
    }
}
