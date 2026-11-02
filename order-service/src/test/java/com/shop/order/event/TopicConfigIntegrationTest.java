package com.shop.order.event;

import com.shop.order.IntegrationTest;
import org.apache.kafka.clients.admin.TopicDescription;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaAdmin;

import static org.assertj.core.api.Assertions.assertThat;

// The application starts against the test Kafka (an empty container), so every topic in it was created at startup
@IntegrationTest
class TopicConfigIntegrationTest {

    // The same KafkaAdmin that created the topics; here it only asks Kafka about them
    @Autowired
    KafkaAdmin kafkaAdmin;

    @Test
    void ordersPlacedIsCreatedAtStartupWithThreePartitions() {
        TopicDescription topic = kafkaAdmin.describeTopics(TopicConfig.ORDERS_PLACED).get(TopicConfig.ORDERS_PLACED);

        assertThat(topic.partitions()).hasSize(3);
    }
}
