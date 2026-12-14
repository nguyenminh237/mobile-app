package com.rinminh.backend_app.wallet.dto.response;

import com.rinminh.backend_app.wallet.enums.WalletKind;
import java.time.Instant;

public record WalletResponse(String id, String name, WalletKind kind, String currency,
        String openingBalance, String balance, String allocated, String available,
        Instant closedAt, long version, Instant createdAt, Instant updatedAt) { }
