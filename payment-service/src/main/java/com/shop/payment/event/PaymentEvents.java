package com.shop.payment.event;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

// payment-service's events. "Publish" means: write the event into the outbox (V3), in the caller's transaction, the
// Stripe webhook's (step 10.2). It is committed together with the payment's new status, or rolled back with it.
// OutboxRelay sends it to Kafka a moment later, and keeps trying while Kafka is away.
// Before, the webhook waited for Kafka inside its transaction and answered 503 when Kafka did not confirm, so Stripe
// had to send the event again; and when the commit failed after Kafka's confirmation, the event was out without the
// change. Now Kafka being away no longer concerns the webhook: Stripe gets its 200, and the event waits in the outbox
@Component
public class PaymentEvents {

    private final OutboxRepository outbox;
    // Spring Boot's Jackson mapper: the event becomes JSON here, once. The relay sends that text unchanged
    private final JsonMapper jsonMapper;

    PaymentEvents(OutboxRepository outbox, JsonMapper jsonMapper) {
        this.outbox = outbox;
        this.jsonMapper = jsonMapper;
    }

    // MANDATORY: these methods join the caller's transaction, and refuse to run without one
    // (IllegalTransactionStateException): an event committed on its own would break the outbox's promise

    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(PaymentSucceeded event) {
        record(TopicConfig.PAYMENTS_SUCCEEDED, event.orderId(), event);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(PaymentFailed event) {
        record(TopicConfig.PAYMENTS_FAILED, event.orderId(), event);
    }

    // Our event's id for the Stripe event that caused it: always the same UUID for the same Stripe event id (a
    // "name-based" UUID: computed from the name instead of drawn at random). Handled again after a retry, the Stripe
    // event produces our event again with the same id
    public static UUID eventIdFor(String stripeEventId) {
        return UUID.nameUUIDFromBytes(("payment-event:" + stripeEventId).getBytes(StandardCharsets.UTF_8));
    }

    // Key = the order's id: all events of one order go to the same partition, in order
    private void record(String topic, long orderId, Object event) {
        outbox.save(new OutboxEvent(topic, Long.toString(orderId), jsonMapper.writeValueAsString(event)));
    }
}
