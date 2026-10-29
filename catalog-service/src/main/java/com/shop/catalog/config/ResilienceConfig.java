package com.shop.catalog.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;

// Turns on Spring's own @Retryable (new in Spring Framework 7, no extra library): Spring wraps every bean with a
// @Retryable method in a proxy that calls the method again when it throws one of the listed exceptions.
// Used for a local database conflict (StockReservationController). Calls to OTHER services get their retries from
// Resilience4j in Phase 10, together with circuit breakers
@Configuration(proxyBeanMethods = false)
@EnableResilientMethods
public class ResilienceConfig {
}
