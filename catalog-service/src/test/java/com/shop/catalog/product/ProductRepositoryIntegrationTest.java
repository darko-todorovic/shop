package com.shop.catalog.product;

import com.shop.catalog.IntegrationTest;
import com.shop.catalog.category.Category;
import com.shop.catalog.category.CategoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

// Tests our JPQL search query against a real PostgreSQL
@IntegrationTest
class ProductRepositoryIntegrationTest {

    private static final PageRequest FIRST_PAGE_BY_NAME = PageRequest.of(0, 10, Sort.by("name"));

    @Autowired
    ProductRepository productRepository;

    @Autowired
    CategoryRepository categoryRepository;

    private Category books;
    private Category games;

    // Runs before EVERY test: each test starts from the same known data, whatever the previous test did
    @BeforeEach
    void setUp() {
        productRepository.deleteAllInBatch(); // products first: they point to categories
        categoryRepository.deleteAllInBatch();

        books = categoryRepository.save(new Category("Books"));
        games = categoryRepository.save(new Category("Games"));
        productRepository.save(new Product("Clean Code", null, new BigDecimal("39.90"), 10, books));
        productRepository.save(new Product("Effective Java", null, new BigDecimal("45.00"), 5, books));
        productRepository.save(new Product("Chess Set", null, new BigDecimal("59.00"), 3, games));
    }

    @Test
    void emptyTextAndNoCategoryReturnAllProducts() {
        Page<Product> page = productRepository.search(null, "", FIRST_PAGE_BY_NAME);

        assertThat(page.getContent())
                .extracting(Product::getName)
                .containsExactly("Chess Set", "Clean Code", "Effective Java");
    }

    @Test
    void filtersByCategory() {
        Page<Product> page = productRepository.search(books.getId(), "", FIRST_PAGE_BY_NAME);

        assertThat(page.getContent())
                .extracting(Product::getName)
                .containsExactly("Clean Code", "Effective Java");
    }

    @Test
    void searchesAnywhereInTheNameIgnoringCase() {
        Page<Product> page = productRepository.search(null, "JAVA", FIRST_PAGE_BY_NAME);

        assertThat(page.getContent())
                .extracting(Product::getName)
                .containsExactly("Effective Java");
    }

    @Test
    void combinesCategoryAndText() {
        // "e" is in all three names, but only Chess Set is in Games
        Page<Product> page = productRepository.search(games.getId(), "e", FIRST_PAGE_BY_NAME);

        assertThat(page.getContent())
                .extracting(Product::getName)
                .containsExactly("Chess Set");
    }

    @Test
    void returnsTheRequestedPageAndTheTotalCount() {
        Page<Product> secondPage = productRepository.search(null, "", PageRequest.of(1, 2, Sort.by("name")));

        assertThat(secondPage.getContent())
                .extracting(Product::getName)
                .containsExactly("Effective Java");
        assertThat(secondPage.getTotalElements()).isEqualTo(3);
        assertThat(secondPage.getTotalPages()).isEqualTo(2);
    }
}
