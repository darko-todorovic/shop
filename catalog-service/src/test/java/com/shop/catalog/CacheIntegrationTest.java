package com.shop.catalog;

import com.shop.catalog.category.Category;
import com.shop.catalog.category.CategoryRepository;
import com.shop.catalog.product.Product;
import com.shop.catalog.product.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.math.BigDecimal;

import static com.shop.catalog.TestTokens.withRole;
import static org.assertj.core.api.Assertions.assertThat;

// Proves that reads are served from Redis, and that every change removes the cache entries it makes wrong.
// The trick: change a row with plain SQL, "behind the cache's back" (no service, no @CacheEvict). If the API then
// still returns the old data, that answer cannot have come from the database
@IntegrationTest
class CacheIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CacheManager cacheManager;

    @Autowired
    StringRedisTemplate redis;

    private Category books;
    private Product cleanCode;

    @BeforeEach
    void setUp() {
        productRepository.deleteAllInBatch();
        categoryRepository.deleteAllInBatch();
        // All test classes share one Redis container: start every test with empty caches, so nothing left over
        // from another test can make a test pass or fail by accident
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());

        books = categoryRepository.save(new Category("Books"));
        cleanCode = productRepository.save(new Product("Clean Code", null, new BigDecimal("39.90"), 10, books));
    }

    @Test
    void secondReadOfAProductComesFromRedis() {
        assertThat(getProduct()).bodyJson().extractingPath("$.name").isEqualTo("Clean Code");

        // The first read stored the product in Redis, as JSON
        assertThat(redis.opsForValue().get("products::" + cleanCode.getId())).contains("\"name\":\"Clean Code\"");

        jdbc.update("update product set name = 'Changed behind the cache' where id = ?", cleanCode.getId());

        assertThat(getProduct()).bodyJson().extractingPath("$.name").isEqualTo("Clean Code");
    }

    @Test
    void updatingAProductRemovesItFromTheCache() {
        getProduct().exchange(); // now cached

        assertThat(mvc.put().uri("/products/{id}", cleanCode.getId())
                .with(withRole("admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Clean Code, 2nd edition", "price": 44.90, "stock": 10, "categoryId": %d}
                        """.formatted(books.getId())))
                .hasStatusOk();

        assertThat(getProduct()).bodyJson().extractingPath("$.name").isEqualTo("Clean Code, 2nd edition");
    }

    @Test
    void deletedProductIsNotServedFromTheCache() {
        getProduct().exchange(); // now cached

        assertThat(mvc.delete().uri("/products/{id}", cleanCode.getId()).with(withRole("admin")))
                .hasStatus(HttpStatus.NO_CONTENT);

        assertThat(getProduct()).hasStatus(HttpStatus.NOT_FOUND);
    }

    // A cached product contains its category's name, so renaming the category must clear the products cache
    @Test
    void renamingACategoryRemovesTheCachedProducts() {
        assertThat(getProduct()).bodyJson().extractingPath("$.category.name").isEqualTo("Books");

        assertThat(mvc.put().uri("/categories/{id}", books.getId())
                .with(withRole("admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Books & Comics"}
                        """))
                .hasStatusOk();

        assertThat(getProduct()).bodyJson().extractingPath("$.category.name").isEqualTo("Books & Comics");
    }

    @Test
    void categoryListIsCachedAndANewCategoryRemovesIt() {
        assertThat(mvc.get().uri("/categories")).bodyJson().extractingPath("$[*].name").asArray()
                .containsExactly("Books");

        jdbc.update("update category set name = 'Changed behind the cache' where id = ?", books.getId());

        // Still the cached list
        assertThat(mvc.get().uri("/categories")).bodyJson().extractingPath("$[*].name").asArray()
                .containsExactly("Books");

        assertThat(mvc.post().uri("/categories")
                .with(withRole("admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Games"}
                        """))
                .hasStatus(HttpStatus.CREATED);

        // The list was removed from the cache, so this one comes from the database, with both changes
        assertThat(mvc.get().uri("/categories")).bodyJson().extractingPath("$[*].name").asArray()
                .containsExactly("Changed behind the cache", "Games");
    }

    private MockMvcTester.MockMvcRequestBuilder getProduct() {
        return mvc.get().uri("/products/{id}", cleanCode.getId());
    }
}
