package com.rinminh.backend_app.saving.dto.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.rinminh.backend_app.common.util.VersionDeserializer;
import jakarta.validation.constraints.*;

public record ArchiveGoalRequest(
        @NotNull @PositiveOrZero @JsonDeserialize(using = VersionDeserializer.class) Long version) { }
