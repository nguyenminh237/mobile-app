package com.rinminh.backend_app.report.service;

import com.rinminh.backend_app.report.dto.response.*;
import com.rinminh.backend_app.report.repository.ReportRepository;
import com.rinminh.backend_app.transaction.service.TransactionQueryService;
import com.rinminh.backend_app.wallet.service.*;
import java.math.*;
import java.time.YearMonth;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ReportService {
    private static final BigDecimal MAX = new BigDecimal("9999999999999999999");
    private final ReportRepository queries;
    private final WalletAccessService access;
    private final WalletService wallets;
    private final TransactionQueryService transactions;
    public ReportService(ReportRepository queries, WalletAccessService access, WalletService wallets, TransactionQueryService transactions) {
        this.queries = queries; this.access = access; this.wallets = wallets; this.transactions = transactions;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OverviewResponse overview(Long owner, YearMonth month) {
        // The first wallet SELECT establishes the MVCC snapshot for all following aggregates/labels.
        var all = wallets.list(owner, true).items();
        BigDecimal balance = BigDecimal.ZERO, allocated = BigDecimal.ZERO, available = BigDecimal.ZERO;
        for (var wallet : all) {
            balance = balance.add(new BigDecimal(wallet.balance()));
            allocated = allocated.add(new BigDecimal(wallet.allocated()));
            available = available.add(new BigDecimal(wallet.available()));
        }
        var totals = new OverviewTotalsResponse(money(balance), money(allocated), money(available), "VND");
        return new OverviewResponse(totals, all, summary(month, queries.totals(owner, month, null)), transactions.recent(owner));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MonthlyReportResponse monthly(Long owner, YearMonth month, Long wallet) {
        if (wallet != null) access.owned(owner, wallet); // Closed history remains readable; foreign/missing 404.
        var totals = queries.totals(owner, month, wallet);
        var summary = summary(month, totals);
        List<ExpenseCategoryTotalResponse> categories = queries.expenses(owner, month, wallet).stream().map(c -> {
            money(c.amount());
            if (totals.expense().signum() <= 0) throw new IllegalStateException("Expense breakdown invariant violated.");
            return new ExpenseCategoryTotalResponse(c.code(), c.label(), c.amount().toPlainString(),
                    c.amount().multiply(BigDecimal.valueOf(100)).divide(totals.expense(), 2, RoundingMode.HALF_UP));
        }).toList();
        return new MonthlyReportResponse(summary.month(), wallet == null ? null : wallet.toString(),
                summary.income(), summary.expense(), summary.net(), categories);
    }

    private static MonthSummaryResponse summary(YearMonth month, ReportRepository.MonthTotals totals) {
        money(totals.income()); money(totals.expense());
        return new MonthSummaryResponse(month.toString(), totals.income().toPlainString(), totals.expense().toPlainString(),
                totals.income().subtract(totals.expense()).toPlainString());
    }
    private static String money(BigDecimal value) {
        // Aggregate SUM can exceed a single DECIMAL19 row; never emit a payload outside the contract.
        if (value == null || value.signum() < 0 || value.compareTo(MAX) > 0 || value.scale() > 0) {
            throw new IllegalStateException("Report money exceeds supported precision or is invalid.");
        }
        return value.toPlainString();
    }
}
