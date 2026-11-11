package com.shop.payment.event;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

// The Kafka topics payment-service publishes to, created at startup by Spring Boot's KafkaAdmin when they are missing
// (like order's orders.placed). One topic per event type (see PLAN.md)
@Configuration(proxyBeanMethods = false)
class TopicConfig {

    static final String PAYMENTS_SUCCEEDED = "payments.succeeded";
    static final String PAYMENTS_FAILED = "payments.failed";

    // 3 partitions: up to 3 instances of a consumer service (order) can read in parallel. The key (the order's id)
    // picks the partition, so all events of one order stay in order. No .replicas(...): the broker's default decides
    @Bean
    NewTopic paymentsSucceededTopic() {
        return TopicBuilder.name(PAYMENTS_SUCCEEDED).partitions(3).build();
    }

    @Bean
    NewTopic paymentsFailedTopic() {
        return TopicBuilder.name(PAYMENTS_FAILED).partitions(3).build();
    }
}
