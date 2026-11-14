package com.shop.catalog;

import com.shop.catalog.category.Category;
import com.shop.catalog.category.CategoryRepository;
import com.shop.catalog.product.Product;
import com.shop.catalog.product.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.math.BigDecimal;

import static com.shop.catalog.TestTokens.withRole;
import static org.assertj.core.api.Assertions.assertThat;

// Sends HTTP requests through the whole application: controller -> service -> repository -> real PostgreSQL
@IntegrationTest
class CatalogApiIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    CategoryRepository categoryRepository;

    private Category books;

    @BeforeEach
    void setUp() {
        productRepository.deleteAllInBatch();
        categoryRepository.deleteAllInBatch();
        books = categoryRepository.save(new Category("Books"));
    }

    @Test
    void createdProductCanBeReadAtItsLocation() {
        MvcTestResult created = mvc.post().uri("/products")
                .with(withRole("admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Clean Code", "price": 39.90, "stock": 10, "categoryId": %d}
                        """.formatted(books.getId()))
                .exchange();

        assertThat(created).hasStatus(HttpStatus.CREATED);
        String location = created.getResponse().getHeader("Location");
        assertThat(location).matches("http://localhost/products/\\d+");

        assertThat(mvc.get().uri(location))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.category.name").isEqualTo("Books");
    }

    // Behind the gateway (step 11.1): the gateway tells catalog where the request really went (X-Forwarded-*), and the
    // Location points there, so the client follows it through the gateway again, not to catalog's own address
    @Test
    void behindTheGatewayTheLocationPointsToTheGateway() {
        MvcTestResult created = mvc.post().uri("/products")
                .with(withRole("admin"))
                .header("X-Forwarded-Proto", "http")
                .header("X-Forwarded-Host", "localhost:8080")
                .header("X-Forwarded-Prefix", "/api")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Clean Code", "price": 39.90, "stock": 10, "categoryId": %d}
                        """.formatted(books.getId()))
                .exchange();

        assertThat(created).hasStatus(HttpStatus.CREATED);
        assertThat(created.getResponse().getHeader("Location")).matches("http://localhost:8080/api/products/\\d+");
    }

    @Test
    void invalidProductIsRejectedWithTheListOfInvalidFields() {
        assertThat(mvc.post().uri("/products")
                .with(withRole("admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "", "price": -5, "categoryId": %d}
                        """.formatted(books.getId())))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.errors[*].field").asArray().containsExactly("name", "price", "stock");

        assertThat(productRepository.count()).isZero(); // nothing was saved
    }

    @Test
    void unknownProductIsA404ProblemDetail() {
        assertThat(mvc.get().uri("/products/{id}", 999_999))
                .hasStatus(HttpStatus.NOT_FOUND)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.detail").isEqualTo("Product 999999 not found");
    }

    @Test
    void searchReturnsAPageWithItsMetadata() {
        productRepository.save(new Product("Effective Java", null, new BigDecimal("45.00"), 5, books));
        productRepository.save(new Product("Java Concurrency in Practice", null, new BigDecimal("49.90"), 2, books));
        productRepository.save(new Product("Clean Code", null, new BigDecimal("39.90"), 10, books));

        // exchange() sends the request once; then we check the same result several times
        MvcTestResult result = mvc.get().uri("/products?q=java&size=1&sort=price,desc").exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.content[0].name").isEqualTo("Java Concurrency in Practice");
        assertThat(result).bodyJson().extractingPath("$.page.totalElements").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.page.totalPages").isEqualTo(2);
    }

    // This one needs a real database: the foreign key from V1 is what refuses the DELETE
    @Test
    void categoryWithProductsCannotBeDeleted() {
        productRepository.save(new Product("Clean Code", null, new BigDecimal("39.90"), 10, books));

        assertThat(mvc.delete().uri("/categories/{id}", books.getId())
                .with(withRole("admin")))
                .hasStatus(HttpStatus.CONFLICT)
                .bodyJson()
                .extractingPath("$.detail").isEqualTo("Category " + books.getId() + " still has products");

        assertThat(categoryRepository.existsById(books.getId())).isTrue();
    }

    @Test
    void apiDocumentationIsAvailableAndDescribesTheKeycloakLogin() {
        MvcTestResult docs = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(docs).hasStatusOk();
        assertThat(docs).bodyJson().extractingPath("$.info.title").isEqualTo("Catalog API");
        assertThat(docs).bodyJson().extractingPath("$.components.securitySchemes.keycloak.type").isEqualTo("oauth2");
        // "Try it out" goes through the gateway (step 11.3)
        assertThat(docs).bodyJson().extractingPath("$.servers[0].url").isEqualTo("/api");
    }

    @Test
    void duplicateCategoryNameIsAConflict() {
        assertThat(mvc.post().uri("/categories")
                .with(withRole("admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Books"}
                        """))
                .hasStatus(HttpStatus.CONFLICT);
    }
}
