package com.shop.catalog.category;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// What a client sends to create or rename a category. The limits match the column in V1
public record CategoryRequest(
        @NotBlank @Size(max = 100) String name) {
}
