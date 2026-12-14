package com.rinminh.backend_app.wallet.dto.request;

import com.rinminh.backend_app.wallet.enums.WalletKind;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.CodePointLength;

public record CreateWalletRequest(
        @NotBlank @CodePointLength(max = 80) String name,
        @NotNull WalletKind kind,
        @NotNull @Pattern(regexp = "^(0|[1-9][0-9]{0,14})$") String openingBalance) {
    public CreateWalletRequest { name = name == null ? null : name.trim(); }
}
