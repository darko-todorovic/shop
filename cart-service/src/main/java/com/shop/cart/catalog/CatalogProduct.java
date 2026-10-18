package com.shop.cart.catalog;

import java.math.BigDecimal;

// cart's OWN copy of a product from catalog-service, with only the fields cart needs. catalog's answer has more
// (description, stock, category, createdAt): Jackson ignores the fields this record does not have. So catalog can
// add fields without breaking cart, and cart does not depend on catalog's code (services share no code)
public record CatalogProduct(Long id, String name, BigDecimal price) {
}
