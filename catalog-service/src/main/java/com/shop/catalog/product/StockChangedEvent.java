package com.shop.catalog.product;

// Published when a product's stock changes without going through ProductService (a stock reservation), so its
// cached copy shows the old stock. It lives in the product package, next to its listener: the reservation code
// already depends on Product, and this way product does not depend on reservation
public record StockChangedEvent(Long productId) {
}
