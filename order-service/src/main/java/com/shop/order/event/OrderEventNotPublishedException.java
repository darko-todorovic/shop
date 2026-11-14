package com.shop.order.event;

// Kafka did not confirm an event in time (not reachable, too slow). Temporary: the transaction that published it is
// rolled back, and the Kafka message that caused it is tried again (config/KafkaConfig: retryable)
public class OrderEventNotPublishedException extends RuntimeException {

    public OrderEventNotPublishedException(String message, Throwable cause) {
        super(message, cause);
    }
}
