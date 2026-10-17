package com.shop.catalog.category;

// Published by CategoryService when a category gets a new name. Whoever keeps a copy of the old name
// (the products cache) listens for it; the category code does not need to know who that is
public record CategoryRenamedEvent(Long categoryId) {
}
