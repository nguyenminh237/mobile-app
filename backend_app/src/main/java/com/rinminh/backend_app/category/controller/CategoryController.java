package com.rinminh.backend_app.category.controller;

import com.rinminh.backend_app.category.dto.response.CategoryListResponse;
import com.rinminh.backend_app.category.enums.CategoryType;
import com.rinminh.backend_app.category.service.CategoryService;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.util.RequestValues;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/categories")
public class CategoryController {
    private final CategoryService categories;
    public CategoryController(CategoryService categories) { this.categories = categories; }

    @GetMapping
    public CategoryListResponse list(HttpServletRequest request) {
        RequestValues.query(request, "type", "includeInactive");
        String raw = request.getParameter("type");
        CategoryType type = null;
        if (raw != null) {
            try { type = CategoryType.valueOf(raw); }
            catch (IllegalArgumentException ex) { throw ApiException.invalidRequest(); }
        }
        String inactive = request.getParameter("includeInactive");
        if (inactive != null && !"true".equals(inactive) && !"false".equals(inactive)) throw ApiException.invalidRequest();
        return categories.list(type, "true".equals(inactive));
    }
}
