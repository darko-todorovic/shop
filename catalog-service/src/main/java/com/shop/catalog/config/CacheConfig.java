package com.shop.catalog.config;

import io.lettuce.core.ClientOptions.DisconnectedBehavior;
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;

// Turns caching on. Spring wraps every bean with @Cacheable or @CacheEvict methods in a proxy, and the proxy
// looks into the cache before calling the real method. Spring Boot sees Redis on the classpath, so the cache
// lives in Redis. Each cache (for example "products") is configured next to the code that uses it.
// The cache must never take the service down: when Redis is unreachable, requests are served from the database
@Configuration(proxyBeanMethods = false)
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    // Log cache errors instead of failing the request (Spring's default)
    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorLogger();
    }

    @Bean
    RedisCacheManagerBuilderCustomizer redisCacheManager(RedisConnectionFactory connectionFactory) {
        return builder -> builder
                .cacheWriter(RedisCacheWriter.create(connectionFactory, writer -> writer
                        // Wait for Redis to confirm every store and delete. By default they are sent in the
                        // background: the request does not wait, and a delete that fails is lost without a trace
                        .immediateWrites()
                        // Clearing a whole cache (allEntries = true) must first find its keys. By default with
                        // KEYS, which walks through every key in Redis at once and blocks all other clients
                        // meanwhile. SCAN walks in batches of 1000 keys, and Redis serves others in between
                        .batchStrategy(BatchStrategies.scan(1000))))
                // Inside a transaction, write to and delete from the cache only after the COMMIT. Otherwise a
                // @CacheEvict could run before the change is in the database, and a read in that moment would put
                // the old data back
                .transactionAware();
    }

    // While the connection to Redis is down, Lettuce by default queues every command and makes the caller wait
    // for Redis to come back, up to the command timeout. Reject them at once instead: the error handler above
    // then sends the request to the database without any waiting
    @Bean
    LettuceClientOptionsBuilderCustomizer rejectCommandsWhileRedisIsDown() {
        return options -> options.disconnectedBehavior(DisconnectedBehavior.REJECT_COMMANDS);
    }
}
