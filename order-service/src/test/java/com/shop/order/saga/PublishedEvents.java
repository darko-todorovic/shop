package com.shop.order.saga;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import com.shop.order.event.OutboxEvent;
import com.shop.order.event.OutboxRepository;
import org.springframework.kafka.core.ConsumerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// What order published for one order, for the saga tests: in the outbox (recorded in the same transaction as the
// order's change, so it is there as soon as the change is), and in Kafka (where the relay puts it a moment later)
final class PublishedEvents {

    private PublishedEvents() {
    }

    // The order's events in the outbox for this topic, sent or not
    static List<OutboxEvent> recorded(OutboxRepository outbox, String topic, long orderId) {
        return outbox.findByMessageKeyOrderById(Long.toString(orderId)).stream()
                .filter(event -> event.getTopic().equals(topic))
                .toList();
    }

    // The order's events in Kafka for this topic right now: read from the beginning up to the current end (as
    // payment's tests do), by a consumer of its own. No waiting: the callers wait for the relay
    static List<ConsumerRecord<String, String>> forOrder(ConsumerFactory<String, String> consumerFactory, String topic,
                                                         long orderId) {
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
            return read.stream().filter(record -> record.key().equals(Long.toString(orderId))).toList();
        }
    }
}
