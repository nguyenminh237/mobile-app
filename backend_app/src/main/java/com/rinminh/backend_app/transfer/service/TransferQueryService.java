package com.rinminh.backend_app.transfer.service;

import com.rinminh.backend_app.common.util.LedgerQuery;
import com.rinminh.backend_app.transfer.dto.response.TransferPageResponse;
import com.rinminh.backend_app.transfer.repository.TransferQueryRepository;
import com.rinminh.backend_app.wallet.service.WalletAccessService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class TransferQueryService {
    private final TransferQueryRepository queries;
    private final WalletAccessService wallets;
    public TransferQueryService(TransferQueryRepository queries, WalletAccessService wallets) {
        this.queries = queries; this.wallets = wallets;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TransferPageResponse list(Long owner, LedgerQuery query) {
        if (query.walletId() != null) wallets.owned(owner, query.walletId());
        return queries.list(owner, query);
    }
}
