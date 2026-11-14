package com.shop.order.catalog;

import com.shop.order.config.Resilience;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

// catalog's own retry and circuit breaker (step 10.4), with the rules from config/Resilience and the numbers from
// config-repo/order-service.properties. Beans, so the same instances serve every checkout (a circuit breaker counts
// the calls of ALL customers), and the tests can reset them
@Configuration(proxyBeanMethods = false)
class CatalogResilienceConfig {

    @Bean
    Retry catalogRetry(@Value("${order.resilience.retry.max-attempts}") int maxAttempts,
                       @Value("${order.resilience.retry.wait}") Duration wait) {
        return Resilience.retry("catalog", CatalogUnavailableException.class, maxAttempts, wait);
    }

    @Bean
    CircuitBreaker catalogCircuitBreaker(@Value("${order.resilience.circuit-breaker.open-for}") Duration openFor) {
        return Resilience.circuitBreaker("catalog", CatalogUnavailableException.class, openFor);
    }
}
