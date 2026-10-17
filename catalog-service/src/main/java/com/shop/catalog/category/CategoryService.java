package com.shop.catalog.category;

import com.shop.catalog.error.ConflictException;
import com.shop.catalog.error.NotFoundException;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.shop.catalog.category.CategoryCacheConfig.ALL;
import static com.shop.catalog.category.CategoryCacheConfig.CATEGORIES;

@Service
@Transactional(readOnly = true)
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final ApplicationEventPublisher events;

    public CategoryService(CategoryRepository categoryRepository, ApplicationEventPublisher events) {
        this.categoryRepository = categoryRepository;
        this.events = events;
    }

    // The whole list is one cache entry. Any change to any category deletes it (see below)
    @Cacheable(cacheNames = CATEGORIES, key = ALL)
    public List<CategoryResponse> findAll() {
        return categoryRepository.findAllByOrderByNameAsc().stream()
                .map(CategoryResponse::from)
                .toList();
    }

    public CategoryResponse findById(Long id) {
        return CategoryResponse.from(findCategory(id));
    }

    @Transactional // a method annotation wins over the class one: this method may write
    @CacheEvict(cacheNames = CATEGORIES, key = ALL)
    public CategoryResponse create(CategoryRequest request) {
        checkNameIsFree(request.name());
        Category category = categoryRepository.save(new Category(request.name()));
        return CategoryResponse.from(category);
    }

    @Transactional
    @CacheEvict(cacheNames = CATEGORIES, key = ALL)
    public CategoryResponse update(Long id, CategoryRequest request) {
        Category category = findCategory(id);
        if (!category.getName().equals(request.name())) {
            checkNameIsFree(request.name());
            // Cached products contain the category's name, so they are now wrong too. The product code
            // listens for this event and clears its cache; this class does not need to know about products
            events.publishEvent(new CategoryRenamedEvent(id));
        }
        category.rename(request.name());
        // No save() needed: the category was loaded in this transaction, so Hibernate notices
        // the change and sends the UPDATE when the transaction commits ("dirty checking")
        return CategoryResponse.from(category);
    }

    // The foreign key decides, not a "has products?" check before the DELETE: such a check could race with
    // a product being added at the same moment, and it would make the category package depend on product
    @Transactional
    @CacheEvict(cacheNames = CATEGORIES, key = ALL)
    public void delete(Long id) {
        Category category = findCategory(id);
        try {
            categoryRepository.delete(category);
            // Send the DELETE now instead of at commit, so a foreign key error is thrown here, inside the try
            categoryRepository.flush();
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("Category " + id + " still has products");
        }
    }

    private Category findCategory(Long id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Category " + id + " not found"));
    }

    private void checkNameIsFree(String name) {
        if (categoryRepository.existsByName(name)) {
            throw new ConflictException("Category '" + name + "' already exists");
        }
    }
}
