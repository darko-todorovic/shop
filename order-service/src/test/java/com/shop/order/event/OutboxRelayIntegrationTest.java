package com.shop.order.event;

import com.shop.order.IntegrationTest;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// The relay as it runs in the application (every 500 ms, on the scheduler's thread), against real Postgres and Kafka:
// the outbox's rows reach Kafka in their order, are marked, and wait while Kafka is away. It works on its own thread,
// so the tests wait with Awaitility. Every test uses an order id of its own
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class) // lets the test read what was logged
class OutboxRelayIntegrationTest {

    @Autowired
    OrderEvents orderEvents;

    @Autowired
    OutboxRepository outbox;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    // The test Kafka itself, so a test can pause it
    @Autowired
    KafkaContainer kafka;

    private final long orderId = ThreadLocalRandom.current().nextLong(2_000_000, 3_000_000);
    private final String key = Long.toString(orderId);

    // An order's whole life in one transaction (only possible in a test): three events, in this order
    @Test
    void theRelaySendsTheEventsInTheirOrderAndMarksThem() {
        transaction.executeWithoutResult(status -> {
            orderEvents.publish(new OrderPlaced(UUID.randomUUID(), Instant.now(), orderId, "alice-id",
                    List.of(new OrderPlaced.Item(5L, 1))));
            orderEvents.publish(new OrderCancelled(UUID.randomUUID(), Instant.now(), orderId, "first"));
            orderEvents.publish(new OrderCancelled(UUID.randomUUID(), Instant.now(), orderId, "second"));
        });

        await().untilAsserted(() -> assertThat(outbox.findByMessageKeyOrderById(key))
                .allSatisfy(event -> assertThat(event.getPublishedAt()).isNotNull()));
        // In Kafka exactly what the outbox holds, byte for byte. The two cancellations share their topic and key, so
        // their partition: there, "first" comes before "second"
        List<OutboxEvent> recorded = outbox.findByMessageKeyOrderById(key);
        assertThat(inKafka("orders.placed")).containsExactly(recorded.get(0).getPayload());
        assertThat(inKafka("orders.cancelled")).containsExactly(recorded.get(1).getPayload(), recorded.get(2).getPayload());
    }

    // "docker pause": Kafka stops answering. The relay's try fails after its 5 seconds and the event stays in the
    // outbox, unmarked. Once Kafka is back, the next run sends it. The failed try may still reach Kafka late (the
    // producer keeps its message and tries again): then Kafka holds the SAME event twice, at least once
    @Test
    void whileKafkaIsAwayTheEventWaitsInTheOutbox(CapturedOutput log) {
        kafkaPaused(true);
        try {
            transaction.executeWithoutResult(status -> orderEvents.publish(
                    new OrderCancelled(UUID.randomUUID(), Instant.now(), orderId, "abandoned")));

            // The relay tries, fails, and tries AGAIN: it never gives the event up, and never marks it unconfirmed
            String notConfirmed = "(orders.cancelled for order " + key + ") not confirmed by Kafka";
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(log.getOut().lines()
                    .filter(line -> line.contains(notConfirmed)).count()).isGreaterThanOrEqualTo(2));
            assertThat(outbox.findByMessageKeyOrderById(key)).singleElement()
                    .satisfies(event -> assertThat(event.getPublishedAt()).isNull());
        } finally {
            kafkaPaused(false);
        }

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(outbox.findByMessageKeyOrderById(key))
                .singleElement().satisfies(event -> assertThat(event.getPublishedAt()).isNotNull()));
        String payload = outbox.findByMessageKeyOrderById(key).getFirst().getPayload();
        assertThat(inKafka("orders.cancelled")).isNotEmpty().allSatisfy(value -> assertThat(value).isEqualTo(payload));
    }

    // The values Kafka holds for this test's order in the topic: read from the beginning to the current end
    private List<String> inKafka(String topic) {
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
            return read.stream().filter(record -> record.key().equals(key)).map(ConsumerRecord::value).toList();
        }
    }

    private void kafkaPaused(boolean pause) {
        var docker = kafka.getDockerClient();
        if (pause) {
            docker.pauseContainerCmd(kafka.getContainerId()).exec();
        } else {
            docker.unpauseContainerCmd(kafka.getContainerId()).exec();
        }
    }
}
