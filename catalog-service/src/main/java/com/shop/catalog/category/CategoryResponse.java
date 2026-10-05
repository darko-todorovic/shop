package com.shop.catalog.category;

// What the API returns for a category. Jackson turns this record into JSON: {"id": 1, "name": "Books"}
public record CategoryResponse(Long id, String name) {

    public static CategoryResponse from(Category category) {
        return new CategoryResponse(category.getId(), category.getName());
    }
}
