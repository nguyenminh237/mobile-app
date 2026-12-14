package com.rinminh.backend_app.transfer.dto.request;

import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.CodePointLength;

public record CreateTransferRequest(
        @NotNull @Pattern(regexp = "[1-9][0-9]{0,18}") String sourceWalletId,
        @NotNull @Pattern(regexp = "[1-9][0-9]{0,18}") String destinationWalletId,
        @NotNull @Pattern(regexp = "[1-9][0-9]{0,14}") String amount,
        @NotNull String occurredOn,
        @CodePointLength(max = 255) String note) { }
