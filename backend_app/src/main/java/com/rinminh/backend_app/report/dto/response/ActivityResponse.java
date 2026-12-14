package com.rinminh.backend_app.report.dto.response;

import com.rinminh.backend_app.report.enums.ActivityKind;

public sealed interface ActivityResponse permits TransactionActivityResponse, TransferActivityResponse {
    ActivityKind kind();
}
