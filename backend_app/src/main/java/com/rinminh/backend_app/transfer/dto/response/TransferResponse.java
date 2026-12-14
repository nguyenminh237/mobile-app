package com.rinminh.backend_app.transfer.dto.response;

import java.time.*;

public record TransferResponse(String id, String sourceWalletId, String destinationWalletId,
        String amount, LocalDate occurredOn, String note, Instant createdAt) { }
