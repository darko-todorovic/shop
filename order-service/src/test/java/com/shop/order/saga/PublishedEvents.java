package com.shop.order.saga;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.core.ConsumerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// What order published to a topic for one order, for the saga tests. No waiting: order publishes and waits for
// Kafka's confirmation BEFORE it commits, so once a test sees the new status, the event is in Kafka. The topic is
// read from its beginning up to its current end (as payment's tests do), by a consumer of its own
final class PublishedEvents {

    private PublishedEvents() {
    }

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
