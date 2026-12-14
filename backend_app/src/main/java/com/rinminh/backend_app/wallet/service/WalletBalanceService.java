package com.rinminh.backend_app.wallet.service;

import com.rinminh.backend_app.wallet.dto.response.WalletResponse;
import com.rinminh.backend_app.wallet.entity.Wallet;
import com.rinminh.backend_app.wallet.repository.WalletBalanceRepository;
import com.rinminh.backend_app.common.exception.ApiException;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.*;

@Service
public class WalletBalanceService {
    private static final BigDecimal MAX = new BigDecimal("9999999999999999999");
    private final WalletBalanceRepository balances;
    public WalletBalanceService(WalletBalanceRepository balances) { this.balances = balances; }

    /** Caller holds every wallet row lock; validate final balances before writing ledger changes. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void checkChanges(Long owner, List<Wallet> wallets, java.util.Map<Long, BigDecimal> deltas) {
        var current = responses(owner, wallets);
        for (var wallet : current) {
            var balance = new BigDecimal(wallet.balance()).add(deltas.getOrDefault(Long.valueOf(wallet.id()), BigDecimal.ZERO));
            if (balance.compareTo(MAX) > 0) throw new ApiException(
                    HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION", "Resulting wallet balance exceeds supported money precision.");
            if (balance.subtract(new BigDecimal(wallet.allocated())).signum() < 0) throw new ApiException(
                    HttpStatus.CONFLICT, "INSUFFICIENT_AVAILABLE_BALANCE", "Wallet has insufficient available balance.");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<WalletResponse> responses(Long owner, List<Wallet> wallets) {
        var totals = balances.totals(owner, wallets.stream().map(Wallet::getId).toList());
        return wallets.stream().map(w -> {
            var t = totals.get(w.getId());
            if (t == null) throw new IllegalStateException("Wallet aggregate missing.");
            var available = t.balance().subtract(t.allocated());
            // Corrupt/out-of-band ledger data must never be silently rendered as valid money.
            for (var value : List.of(t.balance(), t.allocated(), available)) {
                if (value.signum() < 0 || value.compareTo(MAX) > 0) throw new IllegalStateException("Wallet invariant violated.");
            }
            return new WalletResponse(w.getId().toString(), w.getName(), w.getKind(), w.getCurrency(),
                    w.getOpeningBalance().toPlainString(), t.balance().toPlainString(), t.allocated().toPlainString(),
                    available.toPlainString(), w.getClosedAt(), w.getVersion(), w.getCreatedAt(), w.getUpdatedAt());
        }).toList();
    }
}
