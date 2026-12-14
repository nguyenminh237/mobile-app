package com.rinminh.backend_app.transaction.dto.response;

import java.util.List;

public record TransactionPageResponse(List<TransactionResponse> items, int page, int size,
        String totalElements, int totalPages) { }
