package com.rinminh.backend_app.transaction.dto.request;

import com.rinminh.backend_app.transaction.enums.*;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.CodePointLength;

public record CreateTransactionRequest(
        @NotNull @Pattern(regexp = "[1-9][0-9]{0,18}") String walletId,
        @NotNull TransactionType type,
        @NotNull @Pattern(regexp = "[1-9][0-9]{0,14}") String amount,
        @NotBlank @CodePointLength(max = 40) String categoryCode,
        @NotNull String occurredOn,
        @CodePointLength(max = 255) String note,
        @NotNull TransactionSource source) { }
