package com.rinminh.backend_app.report.dto.response;

import com.rinminh.backend_app.transaction.dto.response.TransactionResponse;
import com.rinminh.backend_app.wallet.dto.response.WalletResponse;
import java.util.List;

public record OverviewResponse(OverviewTotalsResponse totals, List<WalletResponse> wallets,
        MonthSummaryResponse monthSummary, List<TransactionResponse> recentTransactions) { }
