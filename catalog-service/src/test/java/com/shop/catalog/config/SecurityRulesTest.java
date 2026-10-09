package com.shop.catalog.config;

import com.shop.catalog.category.CategoryController;
import com.shop.catalog.category.CategoryResponse;
import com.shop.catalog.category.CategoryService;
import com.shop.catalog.product.ProductController;
import com.shop.catalog.product.ProductResponse;
import com.shop.catalog.product.ProductService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static com.shop.catalog.TestTokens.withRole;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// Tests the rules in SecurityConfig: who may do what. The services are mocks, because here we only care
// whether a request gets THROUGH security, not what the service does with it.
@WebMvcTest({ProductController.class, CategoryController.class})
@Import(SecurityConfig.class)
class SecurityRulesTest {

    private static final String VALID_PRODUCT = """
            {"name": "Rubik Cube", "price": 12.50, "stock": 30, "categoryId": 3}
            """;

    @Autowired
    MockMvcTester mvc;

    @MockitoBean
    ProductService productService;

    @MockitoBean
    CategoryService categoryService;

    // ===== Reading is public =====

    @Test
    void anyoneCanSearchProducts() {
        when(productService.search(any(), any(), any())).thenReturn(Page.empty());

        assertThat(mvc.get().uri("/products")).hasStatusOk();
    }

    @Test
    void anyoneCanListCategories() {
        when(categoryService.findAll()).thenReturn(List.of(new CategoryResponse(1L, "Books")));

        assertThat(mvc.get().uri("/categories")).hasStatusOk();
    }

    // ===== Writing needs the admin role =====

    @Test
    void withoutATokenWritingIsUnauthorized() {
        assertThat(mvc.post().uri("/products").contentType(MediaType.APPLICATION_JSON).content(VALID_PRODUCT))
                .hasStatus(HttpStatus.UNAUTHORIZED)
                .headers().containsHeader("WWW-Authenticate");

        verifyNoInteractions(productService);
    }

    @Test
    void aCustomerCannotCreateProducts() {
        assertThat(mvc.post().uri("/products").with(withRole("customer"))
                .contentType(MediaType.APPLICATION_JSON).content(VALID_PRODUCT))
                .hasStatus(HttpStatus.FORBIDDEN);

        verifyNoInteractions(productService);
    }

    @Test
    void anAdminCanCreateProducts() {
        when(productService.create(any())).thenReturn(new ProductResponse(
                42L, "Rubik Cube", null, new BigDecimal("12.50"), 30,
                new CategoryResponse(3L, "Games"), Instant.parse("2026-01-02T03:04:05Z")));

        assertThat(mvc.post().uri("/products").with(withRole("admin"))
                .contentType(MediaType.APPLICATION_JSON).content(VALID_PRODUCT))
                .hasStatus(HttpStatus.CREATED);
    }

    @Test
    void aCustomerCannotDeleteCategories() {
        assertThat(mvc.delete().uri("/categories/1").with(withRole("customer")))
                .hasStatus(HttpStatus.FORBIDDEN);

        verifyNoInteractions(categoryService);
    }

    @Test
    void anAdminCanDeleteCategories() {
        assertThat(mvc.delete().uri("/categories/1").with(withRole("admin")))
                .hasStatus(HttpStatus.NO_CONTENT);
    }

    // ===== Deny by default =====

    @Test
    void unknownUrlsAreLockedForAnonymousUsers() {
        assertThat(mvc.get().uri("/nothing-here")).hasStatus(HttpStatus.UNAUTHORIZED);
    }
}
