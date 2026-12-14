package com.rinminh.backend_app.saving.dto.response;

import java.util.List;
public record GoalEntryPageResponse(List<GoalEntryResponse> items, int page, int size,
        String totalElements, int totalPages) { }
