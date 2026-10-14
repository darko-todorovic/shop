package com.shop.catalog.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.core.NestedExceptionUtils;

// What happens when Redis fails during a cache operation. Spring's default handler throws the exception on,
// so the request fails with 500 although the database works. This one only logs, and the request carries on.
// Only the reason is logged, not the stack trace: while Redis is down, every request ends up here
class CacheErrorLogger implements CacheErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(CacheErrorLogger.class);

    // Reading failed: Spring treats it as "not in the cache" and calls the method, so the database answers
    @Override
    public void handleCacheGetError(RuntimeException e, Cache cache, Object key) {
        log.warn("Cache '{}' unavailable, reading key {} from the database: {}", cache.getName(), key, reason(e));
    }

    // Storing failed: no harm done, the next read just goes to the database again
    @Override
    public void handleCachePutError(RuntimeException e, Cache cache, Object key, Object value) {
        log.warn("Cache '{}' unavailable, key {} not stored: {}", cache.getName(), key, reason(e));
    }

    // Deleting failed: the old entry can still be in Redis (it comes back from Redis's snapshot after a restart)
    // and be served until it expires. That is wrong data, so it is an ERROR
    @Override
    public void handleCacheEvictError(RuntimeException e, Cache cache, Object key) {
        log.error("Cache '{}': could not delete key {}, it may return old data until it expires: {}",
                cache.getName(), key, reason(e));
    }

    @Override
    public void handleCacheClearError(RuntimeException e, Cache cache) {
        log.error("Cache '{}': could not clear it, it may return old data until the entries expire: {}",
                cache.getName(), reason(e));
    }

    // Spring wraps Redis errors in its own exception ("Redis exception"); the real reason is the innermost cause
    private static String reason(RuntimeException e) {
        return NestedExceptionUtils.getMostSpecificCause(e).toString();
    }
}
