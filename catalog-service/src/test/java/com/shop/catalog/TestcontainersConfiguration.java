package com.shop.catalog;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Beans that exist only in tests
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    // A real PostgreSQL in Docker, the same version as in docker/compose.yml. Spring starts the container
    // before the application, and @ServiceConnection hands its URL, user and password to the datasource,
    // so no spring.datasource.* settings are needed in tests. Flyway then creates the tables in it.
    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        // --no-sync: when Postgres creates its empty database, it skips forcing every file onto the disk.
        // Test data is thrown away anyway, and on this machine Docker's disk sometimes stalls exactly there,
        // so the container did not get ready in time (step 9.4)
        return new PostgreSQLContainer("postgres:18").withEnv("POSTGRES_INITDB_ARGS", "--no-sync");
    }

    // A real Redis for the cache. There is no special Redis class: a GenericContainer runs any image.
    // name = "redis" tells Spring which kind of service it is. Spring then connects to this container INSTEAD of
    // the address in spring.data.redis.* (application.properties is not changed; its other Redis settings,
    // such as the timeout, still apply). The container counts as started when Redis logs that it is ready.
    // (The default, waiting until the port answers, took more than 2 minutes on Docker Desktop for Windows)
    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redis() {
        return new GenericContainer<>("redis:8")
                .withExposedPorts(6379)
                .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*\\n", 1));
    }

    // A real Kafka in Docker, the same image as in docker/compose.yml. @ServiceConnection replaces
    // spring.kafka.bootstrap-servers (localhost:9092 from config-repo/application-dev.properties) with this
    // container's address, so catalog's tests never read from your development Kafka, where they would take real
    // events away from the running catalog
    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
        return new KafkaContainer("apache/kafka:4.3.2");
    }
}
