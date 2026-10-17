package com.shop.cart;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

// Every cart is one Redis hash: the key is "cart:{customerId}", with one field per product id and the quantity
// as its value. In redis-cli:  HGETALL cart:33452555-...  ->  "1" "2" "40" "1"  (product 1 twice, product 40 once).
// Each change touches only its own field, inside Redis, so two requests changing the same cart at the same time
// cannot overwrite each other
@Service
public class CartService {

    // StringRedisTemplate sends keys, fields and values as plain text, so redis-cli shows them as they are
    private final StringRedisTemplate redis;
    // The hash commands (HSET, HGETALL, HDEL, ...), with String fields and values
    private final HashOperations<String, String, String> carts;
    private final Duration timeToLive;

    public CartService(StringRedisTemplate redis, @Value("${cart.time-to-live}") Duration timeToLive) {
        this.redis = redis;
        this.carts = redis.opsForHash();
        this.timeToLive = timeToLive;
    }

    public CartResponse getCart(String customerId) {
        // HGETALL: every field and value. A key that does not exist gives an empty map: an empty cart
        Map<String, String> entries = carts.entries(key(customerId));
        List<CartItemResponse> items = entries.entrySet().stream()
                .map(entry -> new CartItemResponse(Long.valueOf(entry.getKey()), Integer.parseInt(entry.getValue())))
                .sorted(Comparator.comparing(CartItemResponse::productId)) // a hash has no order
                .toList();
        return new CartResponse(customerId, items);
    }

    // Quantity 0 removes the product (the validation in CartItemRequest allows 0 to 99)
    public CartResponse setQuantity(String customerId, Long productId, int quantity) {
        if (quantity == 0) {
            removeItem(customerId, productId);
            return getCart(customerId);
        }
        String key = key(customerId);
        carts.put(key, productId.toString(), Integer.toString(quantity)); // HSET: creates the cart if needed
        // EXPIRE: start the 7 days again. Two separate commands: if the service died right between them, this cart
        // would not expire until its next change. Rare and harmless here; a MULTI/EXEC transaction would make
        // both commands one step
        redis.expire(key, timeToLive);
        return getCart(customerId);
    }

    public void removeItem(String customerId, Long productId) {
        String key = key(customerId);
        // HDEL. When the last field goes, Redis deletes the whole key by itself: no empty carts are left behind
        carts.delete(key, productId.toString());
        redis.expire(key, timeToLive); // does nothing if the key is gone
    }

    public void clear(String customerId) {
        redis.delete(key(customerId)); // DEL
    }

    private static String key(String customerId) {
        return "cart:" + customerId;
    }
}
