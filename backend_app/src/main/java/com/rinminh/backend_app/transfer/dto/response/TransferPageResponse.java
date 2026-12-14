package com.rinminh.backend_app.transfer.dto.response;

import java.util.List;

public record TransferPageResponse(List<TransferResponse> items, int page, int size,
        String totalElements, int totalPages) { }
