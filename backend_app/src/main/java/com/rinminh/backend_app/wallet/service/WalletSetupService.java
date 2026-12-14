package com.rinminh.backend_app.wallet.service;

import com.rinminh.backend_app.wallet.repository.WalletRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WalletSetupService {
    private final WalletRepository wallets;
    public WalletSetupService(WalletRepository wallets) { this.wallets = wallets; }

    @Transactional(readOnly = true)
    public boolean hasWallet(Long userId) { return wallets.existsByUserId(userId); }
}
