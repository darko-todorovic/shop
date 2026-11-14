package com.shop.order.event;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

// order-service's events. The only class the rest of order uses for them: checkout and the saga say "this happened",
// without knowing about Kafka.
//
// "Publish" means: write the event into the outbox (V8), in the CALLER's transaction. It is committed together with
// the change it reports, or rolled back with it. Nothing goes to Kafka here: OutboxRelay sends it a moment later, and
// keeps trying while Kafka is away. So the order and its event can no longer disagree (the dual-write problem of
// steps 7.2 and 9.1: an order without its event when Kafka was down, an event without its order when the commit failed)
@Component
public class OrderEvents {

    private final OutboxRepository outbox;
    // Spring Boot's Jackson mapper: the event becomes JSON here, once. The relay sends that text unchanged
    private final JsonMapper jsonMapper;

    OrderEvents(OutboxRepository outbox, JsonMapper jsonMapper) {
        this.outbox = outbox;
        this.jsonMapper = jsonMapper;
    }

    // MANDATORY: these methods join the caller's transaction, and refuse to run without one
    // (IllegalTransactionStateException). Without a transaction the event would be committed on its own, and the
    // outbox would promise nothing

    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(OrderPlaced event) {
        record(TopicConfig.ORDERS_PLACED, event.orderId(), event);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(OrderPaid event) {
        record(TopicConfig.ORDERS_PAID, event.orderId(), event);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(OrderCancelled event) {
        record(TopicConfig.ORDERS_CANCELLED, event.orderId(), event);
    }

    // Key = the order's id, as before: all events of one order go to the same partition
    private void record(String topic, long orderId, Object event) {
        outbox.save(new OutboxEvent(topic, Long.toString(orderId), jsonMapper.writeValueAsString(event)));
    }
}
