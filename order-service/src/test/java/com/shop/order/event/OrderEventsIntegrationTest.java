package com.shop.order.event;

import com.shop.order.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.json.JsonContent;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// OrderEvents writes into the outbox, in the caller's transaction: what the outbox promises, against a real Postgres.
// Every test uses an order id of its own (the relay running in the background publishes the rows; their content
// stays, and so does whether they were written at all)
@IntegrationTest
class OrderEventsIntegrationTest {

    @Autowired
    OrderEvents orderEvents;

    @Autowired
    OutboxRepository outbox;

    @Autowired
    TransactionTemplate transaction;

    private final long orderId = ThreadLocalRandom.current().nextLong(1_000_000, 2_000_000);

    @Test
    void anEventIsRecordedInTheOutboxAsJson() {
        UUID eventId = UUID.randomUUID();

        transaction.executeWithoutResult(status -> orderEvents.publish(new OrderPaid(eventId,
                Instant.parse("2026-11-14T10:15:30Z"), orderId, "alice-id", "alice@example.com",
                List.of(new OrderPaid.Item(5L, "Clean Code", new BigDecimal("39.90"), 2)), new BigDecimal("79.80"))));

        List<OutboxEvent> recorded = outbox.findByMessageKeyOrderById(Long.toString(orderId));
        assertThat(recorded).singleElement().satisfies(event -> {
            assertThat(event.getTopic()).isEqualTo("orders.paid");
            assertThat(new JsonContent(event.getPayload())).isLenientlyEqualTo("""
                    {"eventId": "%s", "occurredAt": "2026-11-14T10:15:30Z", "orderId": %d, "customerId": "alice-id",
                     "customerEmail": "alice@example.com",
                     "items": [{"productId": 5, "productName": "Clean Code", "unitPrice": 39.90, "quantity": 2}],
                     "total": 79.80}
                    """.formatted(eventId, orderId));
        });
    }

    // The point of the outbox: the caller's transaction fails after the event was recorded, and the event goes with
    // it. No event about a change that never happened
    @Test
    void anEventIsRolledBackWithItsTransaction() {
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            orderEvents.publish(new OrderCancelled(UUID.randomUUID(), Instant.now(), orderId, "abandoned"));
            throw new IllegalStateException("the order's change failed after the event was recorded");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(outbox.findByMessageKeyOrderById(Long.toString(orderId))).isEmpty();
    }

    // Without a transaction the event would be committed on its own, and the outbox would promise nothing:
    // Propagation.MANDATORY refuses
    @Test
    void anEventOutsideATransactionIsRefused() {
        OrderCancelled event = new OrderCancelled(UUID.randomUUID(), Instant.now(), orderId, "abandoned");

        assertThatThrownBy(() -> orderEvents.publish(event)).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(outbox.findByMessageKeyOrderById(Long.toString(orderId))).isEmpty();
    }
}
