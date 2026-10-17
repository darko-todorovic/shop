package com.shop.catalog.product;

import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

// The "products" cache: one Redis key per product, "products::{id}", holding the ProductResponse as JSON
@Configuration(proxyBeanMethods = false)
class ProductCacheConfig {

    static final String PRODUCTS = "products";

    // Start from the defaults that Spring Boot built from spring.cache.redis.* (the expiry time) and change only
    // the value format: JSON instead of Java serialization, so an entry can be read in redis-cli.
    // The serializer knows the exact type, so the JSON carries no class names
    @Bean
    RedisCacheManagerBuilderCustomizer productsCache() {
        return builder -> builder.withCacheConfiguration(PRODUCTS, builder.cacheDefaults()
                .serializeValuesWith(SerializationPair.fromSerializer(
                        new JacksonJsonRedisSerializer<>(ProductResponse.class))));
    }
}
