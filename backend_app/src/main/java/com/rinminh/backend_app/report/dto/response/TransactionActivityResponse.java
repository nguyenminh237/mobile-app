package com.rinminh.backend_app.report.dto.response;

import com.rinminh.backend_app.report.enums.ActivityKind;
import com.rinminh.backend_app.transaction.dto.response.TransactionResponse;

public record TransactionActivityResponse(ActivityKind kind, TransactionResponse record) implements ActivityResponse {
    public TransactionActivityResponse {
        if (record == null || kind == null || !kind.name().equals(record.type().name())) {
            throw new IllegalArgumentException("Activity kind must match transaction type.");
        }
    }
}
