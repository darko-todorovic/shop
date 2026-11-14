package com.shop.order.saga;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

// Reads payment-service's events. Two methods, two consumers, each with its own thread, both in the consumer group
// "order-service": every running order instance joins it, so Kafka shares the partitions of each topic out among
// them, and each event is handled by ONE instance. The events of one order have the same key (its id), so they are
// in the same partition of their topic, one after the other (but succeeded and failed are two topics: Kafka keeps
// no order between them).
// The parameter is the message's JSON, converted into order's own record (config/KafkaConfig). What a method throws
// goes to the error handler there: a pause and another try, or the dead letter topic
@Component
class PaymentEventsListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventsListener.class);

    private final PaymentOutcomes outcomes;

    PaymentEventsListener(PaymentOutcomes outcomes) {
        this.outcomes = outcomes;
    }

    @KafkaListener(topics = "payments.succeeded", groupId = "order-service")
    void onPaymentSucceeded(PaymentSucceeded event) {
        log.info("Received PaymentSucceeded {} for order {}", event.eventId(), event.orderId());
        outcomes.succeeded(event);
    }

    @KafkaListener(topics = "payments.failed", groupId = "order-service")
    void onPaymentFailed(PaymentFailed event) {
        log.info("Received PaymentFailed {} for order {}", event.eventId(), event.orderId());
        outcomes.failed(event);
    }
}
