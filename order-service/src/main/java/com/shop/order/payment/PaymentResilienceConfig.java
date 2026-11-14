package com.shop.order.payment;

import com.shop.order.config.Resilience;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

// payment's own retry and circuit breaker (step 10.4), like catalog's: catalog failing does not stop the calls to
// payment, and the other way round
@Configuration(proxyBeanMethods = false)
class PaymentResilienceConfig {

    @Bean
    Retry paymentRetry(@Value("${order.resilience.retry.max-attempts}") int maxAttempts,
                       @Value("${order.resilience.retry.wait}") Duration wait) {
        return Resilience.retry("payment", PaymentUnavailableException.class, maxAttempts, wait);
    }

    @Bean
    CircuitBreaker paymentCircuitBreaker(@Value("${order.resilience.circuit-breaker.open-for}") Duration openFor) {
        return Resilience.circuitBreaker("payment", PaymentUnavailableException.class, openFor);
    }
}
