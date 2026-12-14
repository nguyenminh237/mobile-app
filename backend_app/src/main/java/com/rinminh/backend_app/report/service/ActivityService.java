package com.rinminh.backend_app.report.service;

import com.rinminh.backend_app.common.util.LedgerQuery;
import com.rinminh.backend_app.report.dto.response.ActivityPageResponse;
import com.rinminh.backend_app.report.enums.ActivityKind;
import com.rinminh.backend_app.report.repository.ActivityRepository;
import com.rinminh.backend_app.wallet.service.WalletAccessService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ActivityService {
    private final ActivityRepository activities;
    private final WalletAccessService wallets;
    public ActivityService(ActivityRepository activities, WalletAccessService wallets) {
        this.activities = activities; this.wallets = wallets;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ActivityPageResponse list(Long owner, LedgerQuery query, ActivityKind kind) {
        if (query.walletId() != null) wallets.owned(owner, query.walletId());
        return activities.list(owner, query, kind);
    }
}
