package com.shop.catalog.product;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@Transactional(readOnly = true) // every public method runs in a read-only transaction; lazy loading works inside it
public class ProductService {

    private final ProductRepository productRepository;

    public ProductService(ProductRepository productRepository) {
        this.productRepository = productRepository;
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
}
