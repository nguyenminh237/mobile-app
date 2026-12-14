package com.rinminh.backend_app.transaction.dto.response;

import com.rinminh.backend_app.transaction.enums.*;
import java.time.*;

public record TransactionResponse(String id, String walletId, String walletName, TransactionType type,
        String amount, String categoryCode, String categoryLabel, LocalDate occurredOn, String note,
        TransactionSource source, long version, Instant createdAt, Instant updatedAt) { }
