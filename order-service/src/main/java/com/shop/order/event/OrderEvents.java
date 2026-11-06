package com.shop.order.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

// Publishes order-service's events to Kafka. The only class that knows about Kafka: checkout just says "this
// happened", the same way it uses CustomerCart and StockReservations without knowing about HTTP.
//
// An event that cannot be sent never fails the caller: by then the order is already placed (its stock reserved),
// and a 500 would make the customer believe it was not, and try again. The event is lost instead, and logged.
// Not losing it at all needs the transactional outbox (step 10.1)
@Component
public class OrderEvents {

    private static final Logger log = LoggerFactory.getLogger(OrderEvents.class);

    // Made by Spring Boot from spring.kafka.* (Kafka's address, how keys and values become bytes, acks, max.block.ms)
    private final KafkaTemplate<String, Object> kafkaTemplate;

    OrderEvents(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publish(OrderPlaced event) {
        // Key = the order's id. Kafka computes the partition from the key (a hash of it), so every event of one
        // order goes to the same partition, and consumers read them in the order they were sent
        String key = event.orderId().toString();
        try {
            // send() normally does not wait for Kafka: it puts the message into a buffer and returns at once.
            // A background thread delivers it, and the returned future completes when Kafka has confirmed it (acks),
            // or when it has given up (Kafka went down after it was reachable: up to 2 minutes later)
            kafkaTemplate.send(TopicConfig.ORDERS_PLACED, key, event)
                    .whenComplete((result, failure) -> {
                        if (failure == null) {
                            log.debug("OrderPlaced for order {} stored in partition {} at offset {}",
                                    key, result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
                        } else {
                            notSent(key, failure);
                        }
                    });
        } catch (KafkaException e) {
            // send() itself fails when it waited max.block.ms for Kafka in vain (Kafka was never reachable)
            notSent(key, e);
        }
    }

    // Spring has already logged the failure with its stack trace (LoggingProducerListener). This line says what it
    // means for the shop
    private static void notSent(String orderId, Throwable failure) {
        log.error("OrderPlaced for order {} was not sent, so the customer's cart is not emptied: {}",
                orderId, failure.getMessage());
    }
}
