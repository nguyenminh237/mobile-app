package com.rinminh.backend_app.wallet.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.idempotency.service.*;
import com.rinminh.backend_app.wallet.dto.request.*;
import com.rinminh.backend_app.wallet.dto.response.*;
import com.rinminh.backend_app.wallet.entity.Wallet;
import com.rinminh.backend_app.wallet.repository.WalletRepository;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class WalletService {
    private final WalletRepository wallets;
    private final WalletAccessService access;
    private final WalletBalanceService balances;
    private final WalletCreationService creation;
    private final IdempotencyService idempotency;
    private final Clock clock;
    public WalletService(WalletRepository wallets, WalletAccessService access, WalletBalanceService balances,
            WalletCreationService creation, IdempotencyService idempotency, Clock clock) {
        this.wallets = wallets; this.access = access; this.balances = balances;
        this.creation = creation; this.idempotency = idempotency; this.clock = clock;
    }

    // Deliberately nontransactional: a unique reservation conflict must roll back before reading replay.
    public WalletResponse create(Long owner, String rawKey, CreateWalletRequest input) {
        String key = idempotency.key(rawKey);
        String hash = idempotency.fingerprint("POST", "/api/v1/wallets", input);
        try { return creation.create(owner, key, hash, input); }
        catch (IdempotencyCollisionException ex) {
            return idempotency.replay(owner, key, hash, 201, WalletResponse.class)
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION", "Retry the same request."));
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public WalletListResponse list(Long owner, boolean includeClosed) {
        return new WalletListResponse(balances.responses(owner, wallets.listOwned(owner, includeClosed)));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public WalletResponse detail(Long owner, Long id) {
        return response(owner, access.owned(owner, id));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WalletResponse rename(Long owner, Long id, UpdateWalletRequest input) {
        Wallet wallet = access.lockOwned(owner, id);
        requireVersion(wallet, input.version());
        if (wallets.existsByUserIdAndNameAndIdNot(owner, input.name(), id)) throw WalletCreationService.duplicateName();
        wallet.rename(input.name());
        wallets.flush();
        return response(owner, wallet);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WalletResponse close(Long owner, Long id, CloseWalletRequest input) {
        Wallet wallet = access.lockOwned(owner, id);
        requireVersion(wallet, input.version());
        var current = response(owner, wallet);
        if (!"0".equals(current.balance()) || !"0".equals(current.allocated())) {
            throw new ApiException(HttpStatus.CONFLICT, "WALLET_NOT_EMPTY", "Wallet balance and allocation must both be zero.");
        }
        if (wallet.getClosedAt() == null) {
            wallet.close(clock.instant().truncatedTo(ChronoUnit.MICROS));
            wallets.flush();
        }
        return response(owner, wallet);
    }

    private WalletResponse response(Long owner, Wallet wallet) { return balances.responses(owner, List.of(wallet)).getFirst(); }
    private void requireVersion(Wallet wallet, long version) {
        if (wallet.getVersion() != version) throw new ApiException(HttpStatus.CONFLICT, "STALE_RESOURCE", "Resource changed. Reload before retrying.");
    }
}
