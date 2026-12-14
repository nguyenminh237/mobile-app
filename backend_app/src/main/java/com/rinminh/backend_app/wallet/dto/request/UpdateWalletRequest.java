package com.rinminh.backend_app.wallet.dto.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.rinminh.backend_app.common.util.VersionDeserializer;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.CodePointLength;

public record UpdateWalletRequest(
        @NotBlank @CodePointLength(max = 80) String name,
        @NotNull @PositiveOrZero @JsonDeserialize(using = VersionDeserializer.class) Long version) {
    public UpdateWalletRequest { name = name == null ? null : name.trim(); }
}
