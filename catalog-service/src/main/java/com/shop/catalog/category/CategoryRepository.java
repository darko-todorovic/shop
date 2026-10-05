package com.shop.catalog.category;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

// Spring Data writes the implementation: save, findById, findAll, delete, count, ...
public interface CategoryRepository extends JpaRepository<Category, Long> {

    // Spring Data builds the query from the method name: ... ORDER BY name ASC
    List<Category> findAllByOrderByNameAsc();

    // ... WHERE name = ?  (returns true/false instead of rows)
    boolean existsByName(String name);
}
