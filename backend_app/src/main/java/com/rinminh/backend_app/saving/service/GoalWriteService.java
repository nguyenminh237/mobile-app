package com.rinminh.backend_app.saving.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.idempotency.service.IdempotencyService;
import com.rinminh.backend_app.common.util.*;
import com.rinminh.backend_app.saving.dto.request.*;
import com.rinminh.backend_app.saving.dto.response.*;
import com.rinminh.backend_app.saving.entity.*;
import com.rinminh.backend_app.saving.enums.GoalEntryType;
import com.rinminh.backend_app.saving.repository.*;
import com.rinminh.backend_app.wallet.entity.Wallet;
import com.rinminh.backend_app.wallet.enums.WalletKind;
import com.rinminh.backend_app.wallet.service.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class GoalWriteService {
    private final GoalRepository goals;
    private final GoalEntryRepository entries;
    private final GoalQueryRepository queries;
    private final GoalQueryService responses;
    private final WalletAccessService wallets;
    private final WalletBalanceService balances;
    private final IdempotencyService idempotency;
    private final Clock clock;
    public GoalWriteService(GoalRepository goals, GoalEntryRepository entries, GoalQueryRepository queries,
            GoalQueryService responses, WalletAccessService wallets, WalletBalanceService balances,
            IdempotencyService idempotency, Clock clock) {
        this.goals = goals; this.entries = entries; this.queries = queries; this.responses = responses;
        this.wallets = wallets; this.balances = balances; this.idempotency = idempotency; this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GoalResponse create(Long owner, String key, String hash, CreateGoalRequest input) {
        var replay = idempotency.replay(owner, key, hash, 201, GoalResponse.class);
        if (replay.isPresent()) return replay.get();
        var reservation = idempotency.reserve(owner, key, hash);
        savingsWallet(wallets.lockActiveOwned(owner, List.of(RequestValues.id(input.walletId()))).getFirst());
        var goal = goals.saveAndFlush(new SavingsGoal(owner, RequestValues.id(input.walletId()), input.name(),
                new BigDecimal(input.targetAmount()), deadline(input.deadline())));
        var response = responses.response(owner, goal);
        idempotency.complete(reservation, 201, response);
        return response;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GoalResponse update(Long owner, Long id, UpdateGoalRequest input) {
        var goal = locked(owner, id, true);
        version(goal, input.version()); active(goal);
        goal.replace(input.name(), new BigDecimal(input.targetAmount()), deadline(input.deadline()));
        goals.flush();
        return responses.response(owner, goal);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GoalResponse archive(Long owner, Long id, ArchiveGoalRequest input) {
        // Zero-allocation metadata can be archived even if its wallet has since closed.
        var goal = locked(owner, id, false);
        version(goal, input.version());
        if (current(owner, id).signum() != 0) throw conflict("CONCURRENT_MODIFICATION", "Release this goal's allocation before archiving.");
        if (goal.getArchivedAt() == null) {
            goal.archive(clock.instant().truncatedTo(ChronoUnit.MICROS)); goals.flush();
        }
        return responses.response(owner, goal);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GoalResponse restore(Long owner, Long id, RestoreGoalRequest input) {
        var goal = locked(owner, id, true);
        version(goal, input.version());
        if (goal.getArchivedAt() != null) {
            goal.restore();
            goals.flush();
        }
        // Preserve deadline/history and all ledger rows; status is computed at response time.
        return responses.response(owner, goal);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GoalEntryResponse entry(Long owner, Long id, String key, String hash, CreateGoalEntryRequest input) {
        var replay = idempotency.replay(owner, key, hash, 201, GoalEntryResponse.class);
        if (replay.isPresent()) return replay.get();
        var reservation = idempotency.reserve(owner, key, hash);
        var goal = locked(owner, id, true); active(goal);
        var amount = new BigDecimal(input.amount());
        var current = current(owner, id);
        var wallet = wallets.owned(owner, goal.getWalletId());
        var total = balances.responses(owner, List.of(wallet)).getFirst();
        if (current.compareTo(new BigDecimal(total.allocated())) > 0) throw new IllegalStateException("Goal allocation exceeds wallet allocation.");
        if (input.type() == GoalEntryType.RELEASE) {
            if (amount.compareTo(current) > 0) throw conflict("INSUFFICIENT_AVAILABLE_BALANCE", "Release exceeds this goal's allocation.");
        } else {
            if (amount.compareTo(new BigDecimal(total.available())) > 0) throw conflict("INSUFFICIENT_AVAILABLE_BALANCE", "Wallet has insufficient available balance.");
        }
        var entry = entries.saveAndFlush(new GoalEntry(id, input.type(), amount, input.note()));
        var response = new GoalEntryResponse(entry.getId().toString(), id.toString(), goal.getWalletId().toString(),
                entry.getType(), amount.toPlainString(), entry.getNote(), entry.getCreatedAt());
        idempotency.complete(reservation, 201, response);
        return response;
    }

    private SavingsGoal locked(Long owner, Long id, boolean activeWallet) {
        // Scalar pointer avoids loading a stale managed goal before acquiring the wallet lock.
        Long walletId = goals.ownedWalletId(owner, id).orElseThrow(GoalQueryService::notFound);
        Wallet wallet = activeWallet ? wallets.lockActiveOwned(owner, List.of(walletId)).getFirst() : wallets.lockOwned(owner, walletId);
        savingsWallet(wallet);
        return goals.lockOwned(owner, id).orElseThrow(GoalQueryService::notFound);
    }
    private LocalDate deadline(String raw) {
        var date = DateValues.date(raw);
        if (date.isBefore(LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh")))) || date.isAfter(LocalDate.of(2100,12,31))) throw ApiException.invalidRequest();
        return date;
    }
    private BigDecimal current(Long owner, Long id) {
        var value = queries.currentAmounts(owner, List.of(id)).get(id);
        if (value == null || value.signum() < 0 || value.compareTo(new BigDecimal("9999999999999999999")) > 0)
            throw new IllegalStateException("Goal allocation invariant violated.");
        return value;
    }
    private void savingsWallet(Wallet wallet) {
        if (wallet.getKind() != WalletKind.SAVINGS) throw new ApiException(HttpStatus.BAD_REQUEST,
                "INVALID_REQUEST", "Goal requires a savings wallet.");
    }
    private void active(SavingsGoal goal) {
        if (goal.getArchivedAt() != null) throw conflict("CONCURRENT_MODIFICATION", "Goal is archived.");
    }
    private void version(SavingsGoal goal, long version) {
        if (goal.getVersion() != version) throw conflict("STALE_RESOURCE", "Resource changed. Reload before retrying.");
    }
    private static ApiException conflict(String code, String message) { return new ApiException(HttpStatus.CONFLICT, code, message); }
}
