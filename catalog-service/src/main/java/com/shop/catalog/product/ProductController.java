package com.shop.catalog.product;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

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
    @GetMapping
    public PagedModel<ProductResponse> search(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String q,
            @PageableDefault(size = 20, sort = "name") Pageable pageable) {
        checkSortFields(pageable.getSort());
        // PagedModel: Spring Data's stable JSON shape for a page: {"content": [...], "page": {...}}
        return new PagedModel<>(productService.search(categoryId, q, pageable));
    }

    // ResponseEntity.of: 200 with the product, or 404 when the Optional is empty
    @GetMapping("/{id}")
    public ResponseEntity<ProductResponse> findById(@PathVariable Long id) {
        return ResponseEntity.of(productService.findById(id));
    }

    private static void checkSortFields(Sort sort) {
        for (Sort.Order order : sort) {
            if (!SORTABLE_FIELDS.contains(order.getProperty())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cannot sort by '" + order.getProperty() + "'. Allowed: " + SORTABLE_FIELDS);
            }
        }
    }
}
