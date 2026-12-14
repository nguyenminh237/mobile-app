package com.rinminh.backend_app.saving.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.saving.dto.response.*;
import com.rinminh.backend_app.saving.entity.SavingsGoal;
import com.rinminh.backend_app.saving.enums.GoalStatus;
import com.rinminh.backend_app.saving.repository.*;
import com.rinminh.backend_app.wallet.dto.response.WalletResponse;
import com.rinminh.backend_app.wallet.service.*;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class GoalQueryService {
    private static final BigDecimal MAX = new BigDecimal("9999999999999999999");
    private final GoalRepository goals;
    private final GoalQueryRepository queries;
    private final WalletAccessService wallets;
    private final WalletBalanceService balances;
    private final Clock clock;
    public GoalQueryService(GoalRepository goals, GoalQueryRepository queries, WalletAccessService wallets,
            WalletBalanceService balances, Clock clock) {
        this.goals = goals; this.queries = queries; this.wallets = wallets; this.balances = balances; this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GoalListResponse list(Long owner, boolean archived) {
        return new GoalListResponse(responses(owner, goals.listOwned(owner, archived)));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GoalResponse detail(Long owner, Long id) {
        return response(owner, goals.findByIdAndUserId(id, owner).orElseThrow(GoalQueryService::notFound));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GoalEntryPageResponse entries(Long owner, Long id, int page, int size) {
        Long wallet = goals.ownedWalletId(owner, id).orElseThrow(GoalQueryService::notFound);
        wallets.owned(owner, wallet);
        return queries.entries(owner, id, page, size);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public GoalResponse response(Long owner, SavingsGoal goal) { return responses(owner, List.of(goal)).getFirst(); }

    private List<GoalResponse> responses(Long owner, List<SavingsGoal> items) {
        if (items.isEmpty()) return List.of();
        var walletIds = items.stream().map(SavingsGoal::getWalletId).distinct().toList();
        var owned = wallets.ownedMany(owner, walletIds);
        if (owned.size() != walletIds.size()) throw notFound();
        Map<String, WalletResponse> totals = balances.responses(owner, owned).stream()
                .collect(Collectors.toMap(WalletResponse::id, Function.identity()));
        var currents = queries.currentAmounts(owner, items.stream().map(SavingsGoal::getId).toList());
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh")));
        return items.stream().map(g -> {
            var current = currents.get(g.getId());
            if (current == null || current.signum() < 0 || current.compareTo(MAX) > 0) throw new IllegalStateException("Goal allocation invariant violated.");
            var wallet = totals.get(g.getWalletId().toString());
            GoalStatus status = current.compareTo(g.getTargetAmount()) >= 0 ? GoalStatus.COMPLETED
                    : g.getDeadline().isBefore(today) ? GoalStatus.OVERDUE : GoalStatus.ACTIVE;
            return new GoalResponse(g.getId().toString(), wallet.id(), wallet.name(), g.getName(),
                    g.getTargetAmount().toPlainString(), current.toPlainString(), g.getTargetAmount().subtract(current).max(BigDecimal.ZERO).toPlainString(),
                    wallet.available(), g.getDeadline(), status, current.multiply(BigDecimal.valueOf(100)).divide(g.getTargetAmount(), 2, RoundingMode.HALF_UP),
                    g.getArchivedAt(), g.getVersion(), g.getCreatedAt(), g.getUpdatedAt());
        }).toList();
    }

    static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Resource not found."); }
}
