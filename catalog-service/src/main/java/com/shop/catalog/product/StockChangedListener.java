package com.shop.catalog.product;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import static com.shop.catalog.product.ProductCacheConfig.PRODUCTS;

// Removes the cached copy of a product whose stock changed, like CategoryRenamedListener does for renames
@Component
class StockChangedListener {

    // Only after the COMMIT: a reservation that rolls back (out of stock) changed nothing, and leaves the cache alone.
    // Through @CacheEvict, not by calling the cache directly, so a Redis failure is only logged (CacheErrorLogger)
    // instead of failing a reservation that is already committed
    @TransactionalEventListener
    @CacheEvict(cacheNames = PRODUCTS, key = "#event.productId()")
    public void evictProduct(StockChangedEvent event) {
    }
}
