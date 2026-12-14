package com.rinminh.backend_app.saving.dto.request;

import com.rinminh.backend_app.saving.enums.GoalEntryType;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.CodePointLength;

public record CreateGoalEntryRequest(
        @NotNull GoalEntryType type,
        @NotNull @Pattern(regexp = "^[1-9][0-9]{0,14}$") String amount,
        @CodePointLength(max = 255) String note) { }
