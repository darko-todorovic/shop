package com.shop.payment.event;

import com.shop.payment.IntegrationTest;
import org.apache.kafka.clients.admin.TopicDescription;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// The application starts against the test Kafka (an empty container), so every topic in it was created at startup
@IntegrationTest
class TopicConfigIntegrationTest {

    // The same KafkaAdmin that created the topics; here it only asks Kafka about them
    @Autowired
    KafkaAdmin kafkaAdmin;

    @Test
    void bothPaymentTopicsAreCreatedAtStartupWithThreePartitions() {
        Map<String, TopicDescription> topics =
                kafkaAdmin.describeTopics(TopicConfig.PAYMENTS_SUCCEEDED, TopicConfig.PAYMENTS_FAILED);

        assertThat(topics.get(TopicConfig.PAYMENTS_SUCCEEDED).partitions()).hasSize(3);
        assertThat(topics.get(TopicConfig.PAYMENTS_FAILED).partitions()).hasSize(3);
    }
}
