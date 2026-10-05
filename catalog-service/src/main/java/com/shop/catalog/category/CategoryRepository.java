package com.shop.catalog.category;

import org.springframework.data.jpa.repository.JpaRepository;

// Spring Data writes the implementation: save, findById, findAll, delete, count, ...
public interface CategoryRepository extends JpaRepository<Category, Long> {
}
