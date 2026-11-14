package com.shop.catalog;

import com.shop.catalog.category.Category;
import com.shop.catalog.category.CategoryRepository;
import com.shop.catalog.product.Product;
import com.shop.catalog.product.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;

import static com.shop.catalog.TestTokens.withRole;
import static org.assertj.core.api.Assertions.assertThat;

// The cache must never take the service down: with no Redis at all, every request is answered from Postgres.
// Not @IntegrationTest: this test gets its own Spring context with a Postgres container but NO Redis container,
// and points the service at port 1, where nothing listens.
// No Kafka container either (like cart's RedisDownIntegrationTest): Kafka's address is port 1 too, NOT your
// development Kafka from config-repo, the order-event listener is not started, and no topic is created at startup
// (KafkaAdmin would wait about 40 seconds for a Kafka that is not there)
@SpringBootTest(properties = {
        "spring.data.redis.port=1",
        "spring.kafka.bootstrap-servers=localhost:1",
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false"})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class) // lets the test read what the application logged
class RedisDownIntegrationTest {

    // A nested @TestConfiguration is used IN ADDITION to the application's configuration
    @TestConfiguration(proxyBeanMethods = false)
    static class PostgresOnly {

        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            // --no-sync: see TestcontainersConfiguration
            return new PostgreSQLContainer("postgres:18").withEnv("POSTGRES_INITDB_ARGS", "--no-sync");
        }
    }

    @Autowired
    MockMvcTester mvc;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Test
    void readsAndWritesWorkWithoutRedis(CapturedOutput log) {
        Category books = categoryRepository.save(new Category("Books"));
        Product cleanCode = productRepository.save(new Product("Clean Code", null, new BigDecimal("39.90"), 10, books));

        assertThat(mvc.get().uri("/products/{id}", cleanCode.getId()))
                .hasStatusOk()
                .bodyJson().extractingPath("$.name").isEqualTo("Clean Code");
        assertThat(mvc.get().uri("/categories")).hasStatusOk();

        assertThat(mvc.put().uri("/products/{id}", cleanCode.getId())
                .with(withRole("admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Clean Code, 2nd edition", "price": 44.90, "stock": 10, "categoryId": %d}
                        """.formatted(books.getId())))
                .hasStatusOk();

        assertThat(mvc.get().uri("/products/{id}", cleanCode.getId()))
                .hasStatusOk()
                .bodyJson().extractingPath("$.name").isEqualTo("Clean Code, 2nd edition");

        // Redis really was unreachable, and our CacheErrorLogger said so instead of failing the requests
        assertThat(log).contains("Cache 'products' unavailable, reading key " + cleanCode.getId() + " from the database");
        assertThat(log).contains("Cache 'products': could not delete key " + cleanCode.getId());
    }
}
