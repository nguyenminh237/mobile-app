package com.rinminh.backend_app.transaction.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.rinminh.backend_app.common.util.VersionDeserializer;
import com.rinminh.backend_app.transaction.enums.TransactionType;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.CodePointLength;

public record UpdateTransactionRequest(
        @NotNull @Pattern(regexp = "[1-9][0-9]{0,18}") String walletId,
        @NotNull TransactionType type,
        @NotNull @Pattern(regexp = "[1-9][0-9]{0,14}") String amount,
        @NotBlank @CodePointLength(max = 40) String categoryCode,
        @NotNull String occurredOn,
        @JsonProperty(required = true) @CodePointLength(max = 255) String note,
        @NotNull @PositiveOrZero @JsonDeserialize(using = VersionDeserializer.class) Long version) { }
