package com.shop.notification;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;

// Beans that exist only in tests: a real Kafka and a real Mailpit
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    // The same Kafka image as in docker/compose.yml; @ServiceConnection replaces spring.kafka.bootstrap-servers
    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
        return new KafkaContainer("apache/kafka:4.3.2");
    }

    // The same Mailpit as in docker/compose.yml: SMTP on 1025, its web page and JSON API on 8025. It counts as started
    // when its health address answers
    @Bean
    GenericContainer<?> mailpit() {
        return new GenericContainer<>("axllent/mailpit:v1.33.1")
                .withExposedPorts(1025, 8025)
                .waitingFor(Wait.forHttp("/livez").forPort(8025));
    }

    // Spring Boot has no @ServiceConnection for mail servers, so the container's address is handed over by hand:
    // spring.mail.host and port (localhost:1025 from config-repo) become the container's, once it has started
    @Bean
    DynamicPropertyRegistrar mailpitAddress(GenericContainer<?> mailpit) {
        return registry -> {
            registry.add("spring.mail.host", mailpit::getHost);
            registry.add("spring.mail.port", () -> mailpit.getMappedPort(1025));
        };
    }
}
