package com.rinminh.backend_app.admin.dto.response;

import java.util.List;

public record AdminPageResponse<T>(List<T> items, int page, int size, String totalElements, int totalPages) { }
