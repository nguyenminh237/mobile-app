package com.rinminh.backend_app.transaction.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.transaction.dto.response.*;
import com.rinminh.backend_app.transaction.enums.TransactionType;
import com.rinminh.backend_app.transaction.repository.TransactionQueryRepository;
import com.rinminh.backend_app.wallet.service.WalletAccessService;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class TransactionQueryService {
    private final TransactionQueryRepository queries;
    private final WalletAccessService wallets;
    public TransactionQueryService(TransactionQueryRepository queries, WalletAccessService wallets) {
        this.queries = queries; this.wallets = wallets;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TransactionResponse detail(Long owner, Long id) {
        return queries.detail(owner, id).orElseThrow(TransactionQueryService::notFound);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public java.util.List<TransactionResponse> recent(Long owner) {
        return queries.recent(owner);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TransactionPageResponse list(Long owner, int page, int size, Long wallet, TransactionType type,
            String category, LocalDate from, LocalDate to, String keyword) {
        if (wallet != null) wallets.owned(owner, wallet); // Foreign and missing filter IDs both return 404.
        if (from != null && to != null && from.isAfter(to)) throw ApiException.invalidRequest();
        return queries.list(owner, page, size, wallet, type, category, from, to, keyword);
    }

    static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Resource not found."); }
}
