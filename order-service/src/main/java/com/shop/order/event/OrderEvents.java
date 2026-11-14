package com.shop.order.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

// Publishes order-service's events to Kafka. The only class that knows about Kafka: checkout just says "this
// happened", the same way it uses CustomerCart and StockReservations without knowing about HTTP.
//
// Two ways to publish, because what caused the event can or cannot be repeated:
// - OrderPlaced (publish): caused by a customer's HTTP request, which cannot be repeated for them. If the event
//   cannot be sent, it never fails the caller: by then the order is already placed (its stock reserved), and a 500
//   would make the customer believe it was not, and try again. The event is lost instead, and logged.
// - OrderPaid, OrderCancelled (publishAndWait): caused by a Kafka message (payment's event), which CAN be repeated.
//   So they wait until Kafka has confirmed them, and throw if it does not: the caller's transaction is rolled back,
//   and the payment event is tried again later, like payment's own PaymentEvents does with Stripe's webhook.
// Not losing an event at all needs the transactional outbox (step 10.1)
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

    public void publishAndWait(OrderPaid event) {
        sendAndWait(TopicConfig.ORDERS_PAID, event.orderId(), event);
    }

    public void publishAndWait(OrderCancelled event) {
        sendAndWait(TopicConfig.ORDERS_CANCELLED, event.orderId(), event);
    }

    // Key = the order's id, as for OrderPlaced. get() blocks the caller's thread (a Kafka consumer's, not a customer's)
    // until Kafka has confirmed the message, for 5 seconds at most
    private void sendAndWait(String topic, long orderId, Object event) {
        try {
            SendResult<String, Object> result =
                    kafkaTemplate.send(topic, Long.toString(orderId), event).get(5, TimeUnit.SECONDS);
            log.info("{} for order {} stored in {}-{} at offset {}", event.getClass().getSimpleName(), orderId,
                    topic, result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
        } catch (KafkaException | ExecutionException | TimeoutException e) {
            // send() itself gave up (Kafka was never reachable: max.block.ms), Kafka refused the event, or it did not
            // confirm it within 5 seconds
            throw new OrderEventNotPublishedException(topic + " for order " + orderId + " not confirmed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // keep the "interrupted" flag for whoever stops this thread
            throw new OrderEventNotPublishedException(topic + " for order " + orderId + " interrupted", e);
        }
    }
}
