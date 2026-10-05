package com.shop.catalog.category;

import com.shop.catalog.error.ConflictException;
import com.shop.catalog.error.NotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class CategoryService {

    private final CategoryRepository categoryRepository;

    public CategoryService(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    public List<CategoryResponse> findAll() {
        return categoryRepository.findAllByOrderByNameAsc().stream()
                .map(CategoryResponse::from)
                .toList();
    }

    public CategoryResponse findById(Long id) {
        return CategoryResponse.from(findCategory(id));
    }

    @Transactional // a method annotation wins over the class one: this method may write
    public CategoryResponse create(CategoryRequest request) {
        checkNameIsFree(request.name());
        Category category = categoryRepository.save(new Category(request.name()));
        return CategoryResponse.from(category);
    }

    @Transactional
    public CategoryResponse update(Long id, CategoryRequest request) {
        Category category = findCategory(id);
        if (!category.getName().equals(request.name())) {
            checkNameIsFree(request.name());
        }
        category.rename(request.name());
        // No save() needed: the category was loaded in this transaction, so Hibernate notices
        // the change and sends the UPDATE when the transaction commits ("dirty checking")
        return CategoryResponse.from(category);
    }

    @Transactional
    public void delete(Long id) {
        Category category = findCategory(id);
        try {
            categoryRepository.delete(category);
            // Send the DELETE now instead of at commit, so a foreign key error is thrown here, inside the try
            /*
              FIXME Maybe we should avoid this anti-pattern and to this (but this is a good example of flush() usage):
              if (productRepository.existsByCategoryId(id)) {
                    throw new ConflictException("Category " + id + " still has products");
                }
              categoryRepository.delete(category);
             */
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
