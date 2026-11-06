package com.shop.cart;

import com.shop.cart.catalog.CatalogProduct;
import com.shop.cart.catalog.ProductCatalog;
import com.shop.cart.catalog.ProductNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// Every cart is one Redis hash: the key is "cart:{customerId}", with one field per product id and the quantity
// as its value. In redis-cli:  HGETALL cart:33452555-...  ->  "1" "2" "40" "1"  (product 1 twice, product 40 once).
// Each change touches only its own field, inside Redis, so two requests changing the same cart at the same time
// cannot overwrite each other
@Service
public class CartService {

    private static final Logger log = LoggerFactory.getLogger(CartService.class);
    private static final BigDecimal ZERO = new BigDecimal("0.00"); // an empty cart costs 0.00, not 0

    // StringRedisTemplate sends keys, fields and values as plain text, so redis-cli shows them as they are
    private final StringRedisTemplate redis;
    // The hash commands (HSET, HGETALL, HDEL, ...), with String fields and values
    private final HashOperations<String, String, String> carts;
    // cart.time-to-live, read on every change, so a new value from POST /actuator/refresh applies right away
    private final CartProperties properties;
    private final ProductCatalog catalog;

    public CartService(StringRedisTemplate redis, CartProperties properties, ProductCatalog catalog) {
        this.redis = redis;
        this.carts = redis.opsForHash();
        this.properties = properties;
        this.catalog = catalog;
    }

    public CartResponse getCart(String customerId) {
        // HGETALL: every field and value. A key that does not exist gives an empty map: an empty cart
        String key = key(customerId);
        Map<String, String> entries = carts.entries(key);
        List<CartItemResponse> items = entries.entrySet().stream()
                .map(entry -> toItem(key, Long.valueOf(entry.getKey()), Integer.parseInt(entry.getValue())))
                .flatMap(Optional::stream) // drops the empty ones: products that no longer exist
                .sorted(Comparator.comparing(CartItemResponse::productId)) // a hash has no order
                .toList();
        BigDecimal total = items.stream().map(CartItemResponse::lineTotal).reduce(ZERO, BigDecimal::add);
        return new CartResponse(customerId, items, total);
    }

    // Redis keeps only the product id and the quantity. The name and the price come from catalog on every read,
    // so the customer always sees the CURRENT price. That is one HTTP call per product; catalog answers them
    // from its Redis cache (step 3.1), so they are fast
    private Optional<CartItemResponse> toItem(String key, Long productId, int quantity) {
        try {
            CatalogProduct product = catalog.getProduct(productId); // GET http://catalog-service/products/{productId}
            BigDecimal lineTotal = product.price().multiply(BigDecimal.valueOf(quantity));
            return Optional.of(new CartItemResponse(productId, product.name(), product.price(), quantity, lineTotal));
        } catch (ProductNotFoundException e) {
            // The product was deleted from catalog after it was put into this cart. The cart must not break
            // because of that: remove the product from the cart (HDEL) and leave it out of the answer
            log.info("Product {} no longer exists in catalog, removed from {}", productId, key);
            carts.delete(key, productId.toString());
            return Optional.empty();
        }
    }

    // Quantity 0 removes the product (the validation in CartItemRequest allows 0 to 99)
    public CartResponse setQuantity(String customerId, Long productId, int quantity) {
        if (quantity == 0) {
            removeItem(customerId, productId);
            return getCart(customerId);
        }
        // Only products that exist in catalog may go into a cart. For an unknown id this throws
        // ProductNotFoundException (-> 404) before anything is stored
        catalog.getProduct(productId);
        String key = key(customerId);
        carts.put(key, productId.toString(), Integer.toString(quantity)); // HSET: creates the cart if needed
        // EXPIRE: start the 7 days again. Two separate commands: if the service died right between them, this cart
        // would not expire until its next change. Rare and harmless here; a MULTI/EXEC transaction would make
        // both commands one step
        redis.expire(key, properties.getTimeToLive());
        return getCart(customerId);
    }

    public void removeItem(String customerId, Long productId) {
        String key = key(customerId);
        // HDEL. When the last field goes, Redis deletes the whole key by itself: no empty carts are left behind
        carts.delete(key, productId.toString());
        redis.expire(key, properties.getTimeToLive()); // does nothing if the key is gone
    }

    // Removes these products from the cart, whatever their quantities, and leaves every other product in it.
    // One HDEL with several fields. A product that is not in the cart (any more) is simply skipped by Redis, so
    // calling this twice with the same products changes nothing the second time
    public void removeItems(String customerId, List<Long> productIds) {
        String key = key(customerId);
        carts.delete(key, productIds.stream().map(String::valueOf).toArray());
        redis.expire(key, properties.getTimeToLive()); // does nothing if the key is gone
    }

    public void clear(String customerId) {
        redis.delete(key(customerId)); // DEL
    }

    private static String key(String customerId) {
        return "cart:" + customerId;
    }
}
