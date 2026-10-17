package com.shop.catalog.category;

import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

// The "categories" cache holds a single entry, "categories::all": the whole list of categories as a JSON array.
// Shops show the category menu on every page, and categories almost never change, so it is a good thing to cache
@Configuration(proxyBeanMethods = false)
class CategoryCacheConfig {

    static final String CATEGORIES = "categories";
    // The key in @Cacheable and @CacheEvict is a SpEL expression; 'all' in quotes is a fixed text
    static final String ALL = "'all'";

    // Like the products cache, but the value is a List<CategoryResponse>. A Class object cannot describe that
    // (List.class says nothing about the elements), so the serializer gets a Jackson JavaType instead
    @Bean
    RedisCacheManagerBuilderCustomizer categoriesCache() {
        JavaType listOfCategories = JsonMapper.shared().getTypeFactory()
                .constructCollectionType(List.class, CategoryResponse.class);
        return builder -> builder.withCacheConfiguration(CATEGORIES, builder.cacheDefaults()
                .serializeValuesWith(SerializationPair.fromSerializer(
                        new JacksonJsonRedisSerializer<>(listOfCategories))));
    }
}
