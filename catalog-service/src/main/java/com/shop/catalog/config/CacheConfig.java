package com.shop.catalog.config;

import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// Turns caching on. Spring wraps every bean with @Cacheable or @CacheEvict methods in a proxy, and the proxy
// looks into the cache before calling the real method. Spring Boot sees Redis on the classpath, so the cache
// lives in Redis. Each cache (for example "products") is configured next to the code that uses it
@Configuration(proxyBeanMethods = false)
@EnableCaching
public class CacheConfig {

    // Inside a transaction, write to and delete from the cache only after the COMMIT. Otherwise a @CacheEvict
    // could run before the change is in the database, and a read in that moment would put the old data back
    @Bean
    RedisCacheManagerBuilderCustomizer transactionAwareCaches() {
        return builder -> builder.transactionAware();
    }
}
