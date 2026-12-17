package com.rinminh.backend_app.category.service;

import com.rinminh.backend_app.category.dto.response.*;
import com.rinminh.backend_app.category.enums.CategoryType;
import com.rinminh.backend_app.category.repository.CategoryRepository;
import com.rinminh.backend_app.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {
    private final CategoryRepository categories;
    public CategoryService(CategoryRepository categories) { this.categories = categories; }

    @Transactional(readOnly = true)
    public String requireActive(String code, CategoryType expected) {
        var category = categories.findById(code).filter(c -> c.isActive()).orElseThrow(() ->
                new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "INVALID_CATEGORY", "Category is unavailable."));
        if (category.getType() != expected) throw new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY, "CATEGORY_TYPE_MISMATCH", "Category does not match transaction type.");
        return category.getLabel();
    }

    @Transactional(readOnly = true)
    public CategoryListResponse list(CategoryType type) {
        return list(type, false);
    }

    @Transactional(readOnly = true)
    public CategoryListResponse list(CategoryType type, boolean includeInactive) {
        return new CategoryListResponse(categories.list(type, includeInactive).stream()
                .map(c -> new CategoryResponse(c.getCode(), c.getType(), c.getLabel())).toList());
    }
}
