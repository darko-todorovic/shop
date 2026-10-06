package com.shop.catalog;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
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
        return new PostgreSQLContainer("postgres:18");
    }
}
