package com.shop.catalog.product;

import com.shop.catalog.category.CategoryResponse;

import java.math.BigDecimal;
import java.time.Instant;

// What the API returns for a product. It is separate from the Product entity on purpose
public record ProductResponse(
        Long id,
        String name,
        String description,
        BigDecimal price,
        int stock,
        CategoryResponse category,
        Instant createdAt) {

    static ProductResponse from(Product product) {
        return new ProductResponse(
                product.getId(),
                product.getName(),
                product.getDescription(),
                product.getPrice(),
                product.getStock(),
                CategoryResponse.from(product.getCategory()),
                product.getCreatedAt());
    }
}
