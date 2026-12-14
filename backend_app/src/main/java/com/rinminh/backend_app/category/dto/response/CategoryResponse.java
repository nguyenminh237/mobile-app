package com.rinminh.backend_app.category.dto.response;

import com.rinminh.backend_app.category.enums.CategoryType;

public record CategoryResponse(String code, CategoryType type, String label) { }
