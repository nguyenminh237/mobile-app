package com.rinminh.backend_app.wallet.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.wallet.entity.Wallet;
import com.rinminh.backend_app.wallet.repository.WalletRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class WalletAccessService {
    private final WalletRepository wallets;
    public WalletAccessService(WalletRepository wallets) { this.wallets = wallets; }

    @Transactional(readOnly = true)
    public Wallet owned(Long owner, Long id) {
        return wallets.findByIdAndUserId(id, owner).orElseThrow(WalletAccessService::notFound);
    }

    @Transactional(readOnly = true)
    public java.util.List<Wallet> listActive(Long owner) { return wallets.listOwned(owner, false); }

    @Transactional(readOnly = true)
    public java.util.List<Wallet> ownedMany(Long owner, java.util.Collection<Long> ids) {
        return ids.isEmpty() ? java.util.List.of() : wallets.findByUserIdAndIdIn(owner, ids);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Wallet lockOwned(Long owner, Long id) {
        return wallets.lockOwned(id, owner).orElseThrow(WalletAccessService::notFound);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public java.util.List<Wallet> lockActiveOwned(Long owner, java.util.Collection<Long> ids) {
        return ids.stream().distinct().sorted().map(id -> {
            Wallet wallet = lockOwned(owner, id);
            if (wallet.getClosedAt() != null) throw new ApiException(HttpStatus.CONFLICT,
                    "CONCURRENT_MODIFICATION", "Wallet is closed. Reload and choose an active wallet.");
            return wallet;
        }).toList();
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Resource not found.");
    }
}
