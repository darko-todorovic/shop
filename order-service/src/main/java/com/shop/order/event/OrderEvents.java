package com.shop.order.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

// Publishes order-service's events to Kafka. The only class that knows about Kafka: checkout just says "this
// happened", the same way it uses CustomerCart and StockReservations without knowing about HTTP
@Component
public class OrderEvents {

    private static final Logger log = LoggerFactory.getLogger(OrderEvents.class);

    // Made by Spring Boot from spring.kafka.* (Kafka's address, how keys and values become bytes)
    private final KafkaTemplate<String, Object> kafkaTemplate;

    OrderEvents(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publish(OrderPlaced event) {
        // Key = the order's id. Kafka computes the partition from the key (a hash of it), so every event of one
        // order goes to the same partition, and consumers read them in the order they were sent
        String key = event.orderId().toString();
        // send() normally does not wait for Kafka: it puts the message into a buffer and returns at once.
        // A background thread delivers it, and the returned future completes when Kafka has stored it
        kafkaTemplate.send(TopicConfig.ORDERS_PLACED, key, event)
                .thenAccept(result -> log.debug("OrderPlaced for order {} stored in partition {} at offset {}",
                        key, result.getRecordMetadata().partition(), result.getRecordMetadata().offset()));
    }
}
