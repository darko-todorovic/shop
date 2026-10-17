package com.shop.catalog.product;

import com.shop.catalog.category.CategoryRenamedEvent;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import static com.shop.catalog.product.ProductCacheConfig.PRODUCTS;

// Every cached product contains its category's name, so a renamed category makes them wrong
@Component
class CategoryRenamedListener {

    // @TransactionalEventListener runs this only after the rename is COMMITTED (if it rolls back, nothing happens),
    // so the next read finds the new name in the database. The method is empty: the annotation does the work.
    // allEntries = true deletes every "products::*" entry, because the keys do not say which category a product
    // is in. Renames are rare, so emptying the cache now and then is cheaper than looking for the right entries
    @TransactionalEventListener
    @CacheEvict(cacheNames = PRODUCTS, allEntries = true)
    public void clearProductsCache(CategoryRenamedEvent event) {
    }
}
