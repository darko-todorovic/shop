package com.shop.cart;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;

// Beans that exist only in tests. The same Redis container as in catalog-service's tests (copied, like the rest)
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    // A real Redis, the same version as in docker/compose.yml. name = "redis" tells Spring which kind of service it
    // is. Spring then connects to this container INSTEAD of the address in spring.data.redis.* (application.properties
    // is not changed; its other Redis settings, such as the timeout, still apply). The container counts as started
    // when Redis logs that it is ready (waiting until the port answers takes minutes on Docker Desktop for Windows)
    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redis() {
        return new GenericContainer<>("redis:8")
                .withExposedPorts(6379)
                .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*\\n", 1));
    }

    // A real Kafka in Docker, the same image as in docker/compose.yml. @ServiceConnection replaces
    // spring.kafka.bootstrap-servers (localhost:9092 from config-repo/application-dev.properties) with this
    // container's address, so cart's tests never read from your development Kafka, where they would move the real
    // "cart-service" group's offsets
    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
        return new KafkaContainer("apache/kafka:4.3.2");
    }
}
