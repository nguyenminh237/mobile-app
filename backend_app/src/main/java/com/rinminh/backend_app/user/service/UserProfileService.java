package com.rinminh.backend_app.user.service;

import com.rinminh.backend_app.user.dto.response.UserResponse;
import com.rinminh.backend_app.wallet.service.WalletSetupService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserProfileService {
    private final UserService users;
    private final WalletSetupService wallets;
    public UserProfileService(UserService users, WalletSetupService wallets) { this.users = users; this.wallets = wallets; }

    @Transactional(readOnly = true)
    public UserResponse me(Long userId) { return users.profile(userId, !wallets.hasWallet(userId)); }
}
