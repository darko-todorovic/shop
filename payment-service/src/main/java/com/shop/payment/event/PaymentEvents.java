package com.shop.payment.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

// Publishes payment-service's events to Kafka, and WAITS until Kafka has confirmed each one. Unlike order's
// OrderEvents, which sends and moves on: here the caller is a Stripe webhook, inside its transaction. Only once Kafka
// has the event may the webhook be answered 200, because after a 200 Stripe never sends it again. If Kafka does not
// confirm, the exception rolls the whole webhook back, the answer is 503, and Stripe's own retries try again later
@Component
public class PaymentEvents {

    private static final Logger log = LoggerFactory.getLogger(PaymentEvents.class);

    private final KafkaTemplate<String, Object> kafkaTemplate;

    PaymentEvents(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publish(PaymentSucceeded event) {
        send(TopicConfig.PAYMENTS_SUCCEEDED, event.orderId(), event);
    }

    public void publish(PaymentFailed event) {
        send(TopicConfig.PAYMENTS_FAILED, event.orderId(), event);
    }

    // Our event's id for the Stripe event that caused it: always the same UUID for the same Stripe event id (a
    // "name-based" UUID: computed from the name instead of drawn at random). Handled again after a retry, the Stripe
    // event produces our event again with the same id
    public static UUID eventIdFor(String stripeEventId) {
        return UUID.nameUUIDFromBytes(("payment-event:" + stripeEventId).getBytes(StandardCharsets.UTF_8));
    }

    // Key = the order's id: all events of one order go to the same partition, in order
    private void send(String topic, long orderId, Object event) {
        try {
            SendResult<String, Object> result =
                    kafkaTemplate.send(topic, Long.toString(orderId), event).get(5, TimeUnit.SECONDS);
            log.info("{} for order {} stored in {}-{} at offset {}", event.getClass().getSimpleName(), orderId,
                    topic, result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
        } catch (KafkaException | ExecutionException | TimeoutException e) {
            // send() itself gave up (Kafka was never reachable: max.block.ms), Kafka refused the event, or it did not
            // confirm it within 5 seconds
            throw new PaymentEventNotPublishedException(topic + " for order " + orderId + " not confirmed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // keep the "interrupted" flag for whoever stops this thread
            throw new PaymentEventNotPublishedException(topic + " for order " + orderId + " interrupted", e);
        }
    }
}
