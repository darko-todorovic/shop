package com.shop.payment;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Beans that exist only in tests. The same Postgres container as in order-service's tests (copied, like the rest)
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    // A real PostgreSQL in Docker, the same version as in docker/compose.yml. Spring starts the container
    // before the application, and @ServiceConnection connects the datasource to it INSTEAD of the address in
    // spring.datasource.* (from config-repo/payment-service-dev.properties). Flyway then creates the tables in it
    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        // --no-sync: when Postgres creates its empty database, it skips forcing every file onto the disk.
        // Test data is thrown away anyway, and on this machine Docker's disk sometimes stalls exactly there,
        // so the container did not get ready in time (step 9.4)
        return new PostgreSQLContainer("postgres:18").withEnv("POSTGRES_INITDB_ARGS", "--no-sync");
    }

    // A real Kafka in Docker, the same image as in docker/compose.yml. @ServiceConnection replaces
    // spring.kafka.bootstrap-servers (localhost:9092 from config-repo/application-dev.properties) with this
    // container's address, so tests never create topics or send messages in your development Kafka
    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
        return new KafkaContainer("apache/kafka:4.3.2");
    }
}
