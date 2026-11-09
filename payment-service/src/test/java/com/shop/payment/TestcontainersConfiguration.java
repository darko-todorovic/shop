package com.shop.payment;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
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
        return new PostgreSQLContainer("postgres:18");
    }
}
