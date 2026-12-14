package com.rinminh.backend_app.saving.dto.response;

import com.rinminh.backend_app.saving.enums.GoalEntryType;
import java.time.Instant;

public record GoalEntryResponse(String id, String goalId, String walletId, GoalEntryType type,
        String amount, String note, Instant createdAt) { }
