package com.rinminh.backend_app.report.dto.response;

import com.rinminh.backend_app.report.enums.ActivityKind;
import com.rinminh.backend_app.transfer.dto.response.TransferResponse;

public record TransferActivityResponse(ActivityKind kind, TransferResponse record) implements ActivityResponse {
    public TransferActivityResponse {
        if (kind != ActivityKind.TRANSFER || record == null) throw new IllegalArgumentException("Invalid transfer activity.");
    }
    public TransferActivityResponse(TransferResponse record) { this(ActivityKind.TRANSFER, record); }
}
