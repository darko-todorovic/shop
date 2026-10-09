package com.shop.catalog.product;

import com.shop.catalog.config.OpenApiConfig;
import com.shop.catalog.error.BadRequestException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@Tag(name = "Products", description = "Search, read and manage products") // a group in Swagger UI
@RestController
@RequestMapping("/products") // every endpoint in this class starts with /products
public class ProductController {

    // The client may sort only by these fields; anything else could expose internals or slow queries
    private static final List<String> SORTABLE_FIELDS = List.of("name", "price", "createdAt");

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    // Example: GET /products?categoryId=2&q=key&page=0&size=20&sort=price,desc
    @Operation(summary = "Search products",
            description = "A page of products, filtered by category and/or name. Sortable by name, price and createdAt.")
    @GetMapping
    public PagedModel<ProductResponse> search(
            @Parameter(description = "Only products of this category")
            @RequestParam(required = false) Long categoryId,
            @Parameter(description = "Text to find anywhere in the product name, ignoring upper and lower case")
            @RequestParam(required = false) String q,
            // @ParameterObject: document page, size and sort as three separate parameters
            @ParameterObject @PageableDefault(size = 20, sort = "name") Pageable pageable) {
        checkSortFields(pageable.getSort());
        // PagedModel: Spring Data's stable JSON shape for a page: {"content": [...], "page": {...}}
        return new PagedModel<>(productService.search(categoryId, q, pageable));
    }

    @Operation(summary = "Get one product")
    @GetMapping("/{id}")
    public ProductResponse findById(@PathVariable Long id) {
        return productService.findById(id);
    }

    // @Valid: check the annotations in ProductRequest before this method runs; if any fails -> 400
    @Operation(summary = "Create a product")
    @ApiResponse(responseCode = "201", description = "Created. The Location header points to the new product")
    @SecurityRequirement(name = OpenApiConfig.KEYCLOAK) // needs a token: Swagger UI shows a lock
    @PostMapping
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody ProductRequest request) {
        ProductResponse created = productService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @Operation(summary = "Replace a product", description = "PUT replaces the whole product, so every field must be sent")
    @SecurityRequirement(name = OpenApiConfig.KEYCLOAK) // needs a token: Swagger UI shows a lock
    @PutMapping("/{id}")
    public ProductResponse update(@PathVariable Long id, @Valid @RequestBody ProductRequest request) {
        return productService.update(id, request);
    }

    @Operation(summary = "Delete a product")
    @SecurityRequirement(name = OpenApiConfig.KEYCLOAK) // needs a token: Swagger UI shows a lock
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        productService.delete(id);
    }

    private static void checkSortFields(Sort sort) {
        for (Sort.Order order : sort) {
            if (!SORTABLE_FIELDS.contains(order.getProperty())) {
                throw new BadRequestException("Cannot sort by '" + order.getProperty() + "'. Allowed: " + SORTABLE_FIELDS);
            }
        }
    }
}
