package com.rinminh.backend_app.report.dto.response;

import java.util.List;

public record ActivityPageResponse(List<ActivityResponse> items, int page, int size,
        String totalElements, int totalPages) { }
