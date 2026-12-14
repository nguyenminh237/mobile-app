package com.rinminh.backend_app.wallet.dto.request;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.rinminh.backend_app.common.util.VersionDeserializer;
import jakarta.validation.constraints.*;

public record CloseWalletRequest(
        @NotNull @PositiveOrZero @JsonDeserialize(using = VersionDeserializer.class) Long version) { }
