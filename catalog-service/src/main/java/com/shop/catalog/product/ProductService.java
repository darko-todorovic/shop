package com.shop.catalog.product;

import com.shop.catalog.category.Category;
import com.shop.catalog.category.CategoryRepository;
import com.shop.catalog.error.BadRequestException;
import com.shop.catalog.error.NotFoundException;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.shop.catalog.product.ProductCacheConfig.PRODUCTS;

@Service
@Transactional(readOnly = true) // every public method runs in a read-only transaction; lazy loading works inside it
public class ProductService {

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;

    public ProductService(ProductRepository productRepository, CategoryRepository categoryRepository) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
    }

    // Not cached on purpose: every combination of category, text, page, size and sort would be its own entry,
    // and any change to any product would make many of them wrong, with no simple way to find which ones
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

    // Cache-aside: look for "products::{id}" in Redis first. Found -> return it, this method does not run at all.
    // Not found -> run the method (the database query) and store its result in Redis for the next caller.
    // An exception (404) is never stored
    @Cacheable(cacheNames = PRODUCTS, key = "#id")
    public ProductResponse findById(Long id) {
        return ProductResponse.from(findProduct(id));
    }

    @Transactional // a method annotation wins over the class one: this method may write
    public ProductResponse create(ProductRequest request) {
        Category category = findCategory(request.categoryId());
        Product product = new Product(request.name(), request.description(), request.price(), request.stock(), category);
        return ProductResponse.from(productRepository.save(product));
    }

    // The cached copy is now old: delete it, and the next findById reads the new version from the database.
    // The key must be given: by default it would be built from all parameters, (id, request)
    @Transactional
    @CacheEvict(cacheNames = PRODUCTS, key = "#id")
    public ProductResponse update(Long id, ProductRequest request) {
        Product product = findProduct(id);
        Category category = findCategory(request.categoryId());
        product.update(request.name(), request.description(), request.price(), request.stock(), category);
        // No save() needed: Hibernate notices the change and sends the UPDATE at commit ("dirty checking")
        return ProductResponse.from(product);
    }

    @Transactional
    @CacheEvict(cacheNames = PRODUCTS, key = "#id")
    public void delete(Long id) {
        productRepository.delete(findProduct(id));
    }

    private Product findProduct(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Product " + id + " not found"));
    }

    // The category comes from the request body, so a wrong id is the client's mistake: 400, not 404
    private Category findCategory(Long categoryId) {
        return categoryRepository.findById(categoryId)
                .orElseThrow(() -> new BadRequestException("Category " + categoryId + " does not exist"));
    }
}
