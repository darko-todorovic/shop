package com.shop.catalog.product;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {

    // We always return a product together with its category, so load both in ONE query (a join).
    // Without this, Hibernate runs one extra query per category: the "N+1 queries" problem.
    @Override
    @EntityGraph(attributePaths = "category")
    Optional<Product> findById(Long id);

    // JPQL: like SQL, but about entities and their fields, not tables and columns.
    // categoryId null = all categories. query is never null: "" means no search, because '%%' matches every name.
    // Spring Data adds ORDER BY, OFFSET and LIMIT from the Pageable, and runs a second query to count all matches.
    @EntityGraph(attributePaths = "category")
    @Query("""
            select p from Product p
            where (:categoryId is null or p.category.id = :categoryId)
              and lower(p.name) like lower(concat('%', :query, '%'))
            """)
    Page<Product> search(Long categoryId, String query, Pageable pageable);
}
