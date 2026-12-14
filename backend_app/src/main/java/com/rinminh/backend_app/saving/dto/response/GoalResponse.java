package com.rinminh.backend_app.saving.dto.response;

import com.rinminh.backend_app.saving.enums.GoalStatus;
import java.math.BigDecimal;
import java.time.*;

public record GoalResponse(String id, String walletId, String walletName, String name,
        String targetAmount, String currentAmount, String remainingAmount, String availableInWallet,
        LocalDate deadline, GoalStatus status, BigDecimal progressPercent, Instant archivedAt,
        long version, Instant createdAt, Instant updatedAt) { }
