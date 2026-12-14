package com.rinminh.backend_app.saving.dto.request;

import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.CodePointLength;

public record CreateGoalRequest(
        @NotNull @Pattern(regexp = "^[1-9][0-9]{0,18}$") String walletId,
        @NotBlank @CodePointLength(max = 100) String name,
        @NotNull @Pattern(regexp = "^[1-9][0-9]{0,14}$") String targetAmount,
        @NotNull String deadline) {
    public CreateGoalRequest { name = name == null ? null : name.trim(); }
}
