package com.rinminh.backend_app.wallet.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.idempotency.service.IdempotencyService;
import com.rinminh.backend_app.user.service.UserService;
import com.rinminh.backend_app.wallet.dto.request.CreateWalletRequest;
import com.rinminh.backend_app.wallet.dto.response.WalletResponse;
import com.rinminh.backend_app.wallet.entity.Wallet;
import com.rinminh.backend_app.wallet.repository.WalletRepository;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Separate proxy boundary: reservation, user lock, wallet and replay snapshot commit together. */
@Service
public class WalletCreationService {
    private final WalletRepository wallets;
    private final UserService users;
    private final IdempotencyService idempotency;
    private final WalletBalanceService balances;
    public WalletCreationService(WalletRepository wallets, UserService users, IdempotencyService idempotency, WalletBalanceService balances) {
        this.wallets = wallets; this.users = users; this.idempotency = idempotency; this.balances = balances;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WalletResponse create(Long owner, String key, String hash, CreateWalletRequest input) {
        // Acquire the user X lock before FK inserts take shared locks on that same user.
        // This avoids shared-to-exclusive lock upgrade deadlocks between concurrent creates.
        users.lockForWalletCreation(owner);
        var replay = idempotency.replay(owner, key, hash, 201, WalletResponse.class);
        if (replay.isPresent()) return replay.get();
        var reservation = idempotency.reserve(owner, key, hash);
        if (wallets.existsByUserIdAndName(owner, input.name())) throw duplicateName();
        var wallet = wallets.saveAndFlush(new Wallet(owner, input.name(), input.kind(), new BigDecimal(input.openingBalance())));
        var response = balances.responses(owner, List.of(wallet)).getFirst();
        idempotency.complete(reservation, 201, response);
        return response;
    }

    static ApiException duplicateName() {
        return new ApiException(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION", "Wallet name is already in use. Choose another name.");
    }
}
