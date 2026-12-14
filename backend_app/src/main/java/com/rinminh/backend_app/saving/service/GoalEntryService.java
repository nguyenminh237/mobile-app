package com.rinminh.backend_app.saving.service;

import com.rinminh.backend_app.saving.dto.response.GoalEntryPageResponse;
import com.rinminh.backend_app.saving.repository.*;
import com.rinminh.backend_app.wallet.service.WalletAccessService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class GoalEntryService {
    private final GoalRepository goals;
    private final GoalQueryRepository queries;
    private final WalletAccessService wallets;
    public GoalEntryService(GoalRepository goals, GoalQueryRepository queries, WalletAccessService wallets) {
        this.goals = goals; this.queries = queries; this.wallets = wallets;
    }
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GoalEntryPageResponse list(Long owner, Long id, int page, int size) {
        Long wallet = goals.ownedWalletId(owner, id).orElseThrow(GoalQueryService::notFound);
        wallets.owned(owner, wallet);
        return queries.entries(owner, id, page, size);
    }
}
