package com.rinminh.backend_app.saving.dto.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.rinminh.backend_app.common.util.VersionDeserializer;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.CodePointLength;

public record UpdateGoalRequest(
        @NotBlank @CodePointLength(max = 100) String name,
        @NotNull @Pattern(regexp = "^[1-9][0-9]{0,14}$") String targetAmount,
        @NotNull String deadline,
        @NotNull @PositiveOrZero @JsonDeserialize(using = VersionDeserializer.class) Long version) {
    public UpdateGoalRequest { name = name == null ? null : name.trim(); }
}
