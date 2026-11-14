package com.shop.payment.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

// Sends the outbox's events to Kafka (step 10.2, a copy of order-service's relay from 10.1). Every
// payment.outbox.interval (500 ms) it takes the oldest events not published yet, sends them one by one, waits until
// Kafka has confirmed each one, and only then marks it published.
//
// AT LEAST ONCE: if payment stops (or the database does not answer) after Kafka's confirmation but before the mark,
// the next run sends that event again. It is the same row, so the same JSON and the same eventId: consumers can tell
// a repeat (step 10.3). The other way round is impossible: nothing is marked before Kafka has it, so no event is lost.
//
// One payment-service instance is assumed: two relays would send the same rows twice (still at least once, only
// wasteful). Several instances would lock the rows they work on (select ... for update skip locked) or elect one relay
@Component
class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outbox;
    // Spring Boot's KafkaTemplate: key and value as plain text (the String serializer), so Kafka gets the outbox's
    // JSON exactly as it was written
    private final KafkaTemplate<String, String> kafkaTemplate;

    OutboxRelay(OutboxRepository outbox, KafkaTemplate<String, String> kafkaTemplate) {
        this.outbox = outbox;
        this.kafkaTemplate = kafkaTemplate;
    }

    // fixedDelay: the next run starts 500 ms after this one ENDED, so runs never overlap
    @Scheduled(fixedDelayString = "${payment.outbox.interval}")
    public void publishPending() {
        for (OutboxEvent event : outbox.findTop100ByPublishedAtIsNullOrderById()) {
            if (!send(event)) {
                // Stop here: the events behind this one must not overtake it (the next event of the same order would
                // reach Kafka first). The next run starts again with this one
                return;
            }
            event.markPublished();
            outbox.save(event); // its own short transaction: UPDATE outbox_event SET published_at = ...
        }
    }

    // Waits up to 5 seconds for Kafka's confirmation (acks=all, config-repo/payment-service.properties)
    private boolean send(OutboxEvent event) {
        try {
            var result = kafkaTemplate.send(event.getTopic(), event.getMessageKey(), event.getPayload())
                    .get(5, TimeUnit.SECONDS);
            log.debug("Outbox event {} stored in {}-{} at offset {}", event.getId(), event.getTopic(),
                    result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
            return true;
        } catch (KafkaException | ExecutionException | TimeoutException e) {
            // Kafka not reachable (send() gave up after max.block.ms), refused, or too slow. Not lost: still in the
            // outbox. (The producer may still deliver this attempt late, and the next run sends it again: a repeat)
            log.warn("Outbox event {} ({} for order {}) not confirmed by Kafka, the next run tries again: {}",
                    event.getId(), event.getTopic(), event.getMessageKey(),
                    NestedExceptionUtils.getMostSpecificCause(e).toString()); // a timeout has no message, only its class
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // the application is stopping: leave the rest for the next start
            return false;
        }
    }
}
