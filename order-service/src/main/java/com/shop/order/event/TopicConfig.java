package com.shop.order.event;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

// The Kafka topics order-service publishes to. At startup, Spring Boot's KafkaAdmin collects every NewTopic bean,
// asks Kafka which of these topics exist, and creates the missing ones. Existing topics are not created again,
// and nothing is ever deleted
@Configuration(proxyBeanMethods = false)
class TopicConfig {

    // One topic per event type (see PLAN.md). The publisher (step 7.2b) uses the same constant
    static final String ORDERS_PLACED = "orders.placed";
    static final String ORDERS_PAID = "orders.paid";
    static final String ORDERS_CANCELLED = "orders.cancelled";

    @Bean
    NewTopic ordersPlacedTopic() {
        return TopicBuilder.name(ORDERS_PLACED)
                // Up to 3 instances of a consumer service (cart) can read in parallel, one partition each.
                // The key (orderId, step 7.2b) picks the partition, so all events of one order stay in order
                .partitions(3)
                // No .replicas(...): the broker's own default decides (default.replication.factor). That is 1 on
                // our one-broker Kafka, and a production cluster sets 3 there, so this code fits both
                .build();
    }

    // The same for the outcome of an order (step 9.1): read by catalog, and orders.paid by notification too
    @Bean
    NewTopic ordersPaidTopic() {
        return TopicBuilder.name(ORDERS_PAID).partitions(3).build();
    }

    @Bean
    NewTopic ordersCancelledTopic() {
        return TopicBuilder.name(ORDERS_CANCELLED).partitions(3).build();
    }
}
