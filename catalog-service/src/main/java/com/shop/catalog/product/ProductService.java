package com.shop.catalog.product;

import com.shop.catalog.category.Category;
import com.shop.catalog.category.CategoryRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

@Service
@Transactional(readOnly = true) // every public method runs in a read-only transaction; lazy loading works inside it
public class ProductService {

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;

    public ProductService(ProductRepository productRepository, CategoryRepository categoryRepository) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
    }

    public Page<ProductResponse> search(Long categoryId, String query, Pageable pageable) {
        // Sort by id last: products with equal values (e.g. the same price) then always come in the same
        // order, so no product shows up twice or goes missing when the client moves between pages
        Sort stableSort = pageable.getSort().and(Sort.by("id"));
        Pageable stablePageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), stableSort);

        // Never pass null text to the query: Postgres cannot tell the type of a null used inside lower(...)
        String text = (query == null) ? "" : query.strip();

        return productRepository.search(categoryId, text, stablePageable)
                .map(ProductResponse::from);
    }

    public Optional<ProductResponse> findById(Long id) {
        return productRepository.findById(id)
                .map(ProductResponse::from);
    }

    @Transactional // a method annotation wins over the class one: this method may write
    public ProductResponse create(ProductRequest request) {
        Category category = findCategory(request.categoryId());
        Product product = new Product(request.name(), request.description(), request.price(), request.stock(), category);
        return ProductResponse.from(productRepository.save(product));
    }

    @Transactional
    public ProductResponse update(Long id, ProductRequest request) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product " + id + " not found"));
        Category category = findCategory(request.categoryId());
        product.update(request.name(), request.description(), request.price(), request.stock(), category);
        // No save() needed: Hibernate notices the change and sends the UPDATE at commit ("dirty checking")
        return ProductResponse.from(product);
    }

    @Transactional
    public void delete(Long id) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product " + id + " not found"));
        productRepository.delete(product);
    }

    // The category comes from the request body, so a wrong id is the client's mistake: 400, not 404
    private Category findCategory(Long categoryId) {
        return categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Category " + categoryId + " does not exist"));
    }
}
