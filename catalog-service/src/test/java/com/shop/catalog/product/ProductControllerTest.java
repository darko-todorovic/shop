package com.shop.catalog.product;

import com.shop.catalog.category.CategoryResponse;
import com.shop.catalog.error.NotFoundException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import com.shop.catalog.config.SecurityConfig;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.math.BigDecimal;
import java.time.Instant;

import static com.shop.catalog.TestTokens.withRole;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// A "slice" test: Spring starts only the web layer for ProductController (the controller, JSON, validation,
// GlobalExceptionHandler). No services, no repositories, no database, no Docker. That makes it fast.
@WebMvcTest(ProductController.class)
@Import(SecurityConfig.class) // a slice does not load @Configuration classes; without this, Spring Boot would lock everything
class ProductControllerTest {

    @Autowired
    MockMvcTester mvc;

    // A Mockito mock replaces the real ProductService. It returns nothing unless we tell it what to return,
    // and it records every call, so we can check what the controller passed to it
    @MockitoBean
    ProductService productService;

    @Test
    void searchPassesFiltersAndPagingToTheService() {
        when(productService.search(any(), any(), any())).thenReturn(Page.empty());

        assertThat(mvc.get().uri("/products?categoryId=2&q=java&page=1&size=5&sort=price,desc"))
                .hasStatusOk();

        // ArgumentCaptor catches the Pageable the controller built from the URL, so we can look inside it
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(productService).search(eq(2L), eq("java"), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(1);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
        assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "price"));
    }

    @Test
    void searchUsesTheDefaultsWhenTheClientSendsNothing() {
        when(productService.search(any(), any(), any())).thenReturn(Page.empty());

        assertThat(mvc.get().uri("/products")).hasStatusOk();

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(productService).search(isNull(), isNull(), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by("name"));
    }

    @Test
    void pageSizeIsLimitedTo100() {
        when(productService.search(any(), any(), any())).thenReturn(Page.empty());

        assertThat(mvc.get().uri("/products?size=1000")).hasStatusOk();

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(productService).search(any(), any(), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
    }

    @Test
    void sortingByAFieldThatIsNotAllowedIsRejectedBeforeTheServiceIsCalled() {
        assertThat(mvc.get().uri("/products?sort=description"))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson()
                .extractingPath("$.detail").isEqualTo("Cannot sort by 'description'. Allowed: [name, price, createdAt]");

        verifyNoInteractions(productService);
    }

    @Test
    void invalidProductNeverReachesTheService() {
        assertThat(mvc.post().uri("/products")
                .with(withRole("admin"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "", "price": 10.999, "stock": -1, "categoryId": 1}
                        """))
                .hasStatus(HttpStatus.BAD_REQUEST)
                .bodyJson()
                .extractingPath("$.errors[*].field").asArray().containsExactly("name", "price", "stock");

        verifyNoInteractions(productService);
    }

    // The JSON is a contract with clients (cart-service, the frontend): field names and formats must not change by accident
    @Test
    void productIsWrittenAsJsonWithTheExpectedFields() {
        when(productService.findById(42L)).thenReturn(new ProductResponse(
                42L, "Clean Code", "A handbook", new BigDecimal("39.90"), 10,
                new CategoryResponse(1L, "Books"), Instant.parse("2026-01-02T03:04:05Z")));

        MvcTestResult result = mvc.get().uri("/products/42").exchange();

        assertThat(result).hasStatusOk().hasContentType(MediaType.APPLICATION_JSON);
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo("Clean Code");
        assertThat(result).bodyJson().extractingPath("$.category.name").isEqualTo("Books");
        assertThat(result).bodyJson().extractingPath("$.createdAt").isEqualTo("2026-01-02T03:04:05Z");
    }

    // With a mock, we can make the service fail in ways that are hard to cause with a real database
    @Test
    void notFoundFromTheServiceBecomesA404ProblemDetail() {
        when(productService.findById(42L)).thenThrow(new NotFoundException("Product 42 not found"));

        assertThat(mvc.get().uri("/products/42"))
                .hasStatus(HttpStatus.NOT_FOUND)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.detail").isEqualTo("Product 42 not found");
    }

    @Test
    void unexpectedErrorDoesNotRevealItsMessage() {
        when(productService.findById(42L)).thenThrow(new IllegalStateException("database password is 1234"));

        MvcTestResult result = mvc.get().uri("/products/42").exchange();

        assertThat(result).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(result).bodyJson().extractingPath("$.detail").isEqualTo("Something went wrong on our side");
        assertThat(result).bodyText().doesNotContain("1234");
    }
}
