package com.shop.cart.catalog;

// catalog-service does not know this product: it never existed, or it was deleted
public class ProductNotFoundException extends RuntimeException {

    public ProductNotFoundException(Long productId) {
        super("Product " + productId + " does not exist");
    }
}
