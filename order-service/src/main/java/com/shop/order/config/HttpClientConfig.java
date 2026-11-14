package com.shop.order.config;

import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// The HTTP client under all of order's RestClients (cart, catalog, payment): Apache HttpClient 5, as Spring Boot
// would pick it anyway (it is on the classpath through Eureka). Defined here for one change: its own retries are
// switched off. By default it repeats a request answered 503 once, by itself, even a POST, and a request whose
// connection broke. Under our retry (config/Resilience, step 10.4) that doubled every try: 3 tries became 6 requests
// to a service that had just said it cannot cope. Retries stacked on retries multiply like that, and that is how a
// retry storm grows. Now there is ONE retry policy, ours, and only where a call is safe to repeat (catalog, payment).
// Spring Boot uses this builder instead of its own and still applies each group's timeouts to it
@Configuration(proxyBeanMethods = false)
public class HttpClientConfig {

    @Bean
    ClientHttpRequestFactoryBuilder<?> httpClientWithoutItsOwnRetries() {
        return ClientHttpRequestFactoryBuilder.httpComponents()
                .withHttpClientCustomizer(HttpClientBuilder::disableAutomaticRetries);
    }
}
