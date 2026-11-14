package com.shop.order.event;

import com.shop.order.IntegrationTest;
import org.apache.kafka.clients.admin.TopicDescription;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaAdmin;

import static org.assertj.core.api.Assertions.assertThat;

// The application starts against the test Kafka (an empty container), so every topic in it was created at startup
@IntegrationTest
class TopicConfigIntegrationTest {

    // The same KafkaAdmin that created the topics; here it only asks Kafka about them
    @Autowired
    KafkaAdmin kafkaAdmin;

    // Once per topic order publishes to
    @ParameterizedTest
    @ValueSource(strings = {TopicConfig.ORDERS_PLACED, TopicConfig.ORDERS_PAID, TopicConfig.ORDERS_CANCELLED})
    void isCreatedAtStartupWithThreePartitions(String topicName) {
        TopicDescription topic = kafkaAdmin.describeTopics(topicName).get(topicName);

        assertThat(topic.partitions()).hasSize(3);
    }
}
