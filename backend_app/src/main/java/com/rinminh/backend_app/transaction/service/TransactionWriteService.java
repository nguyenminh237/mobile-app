package com.rinminh.backend_app.transaction.service;

import com.rinminh.backend_app.category.enums.CategoryType;
import com.rinminh.backend_app.category.service.CategoryService;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.idempotency.service.IdempotencyService;
import com.rinminh.backend_app.common.util.*;
import com.rinminh.backend_app.transaction.dto.request.*;
import com.rinminh.backend_app.transaction.dto.response.TransactionResponse;
import com.rinminh.backend_app.transaction.entity.FinancialTransaction;
import com.rinminh.backend_app.transaction.enums.TransactionType;
import com.rinminh.backend_app.transaction.repository.TransactionRepository;
import com.rinminh.backend_app.wallet.service.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class TransactionWriteService {
    private final TransactionRepository transactions;
    private final TransactionQueryService queries;
    private final WalletAccessService wallets;
    private final WalletBalanceService balances;
    private final CategoryService categories;
    private final IdempotencyService idempotency;
    private final Clock clock;

    public TransactionWriteService(TransactionRepository transactions, TransactionQueryService queries,
            WalletAccessService wallets, WalletBalanceService balances, CategoryService categories,
            IdempotencyService idempotency, Clock clock) {
        this.transactions = transactions; this.queries = queries; this.wallets = wallets;
        this.balances = balances; this.categories = categories; this.idempotency = idempotency; this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransactionResponse create(Long owner, String key, String hash, CreateTransaction parsed) {
        var replay = idempotency.replay(owner, key, hash, 201, TransactionResponse.class);
        if (replay.isPresent()) return replay.get();
        var reservation = idempotency.reserve(owner, key, hash);
        var response = record(owner, parsed);
        idempotency.complete(reservation, 201, response);
        return response;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public TransactionResponse record(Long owner, CreateTransaction parsed) {
        var input = parsed.input();
        var locked = wallets.lockActiveOwned(owner, List.of(parsed.walletId()));
        validateDate(parsed.date());
        categories.requireActive(input.categoryCode(), CategoryType.valueOf(input.type().name()));
        BigDecimal amount = new BigDecimal(input.amount());
        balances.checkChanges(owner, locked, Map.of(parsed.walletId(), signed(input.type(), amount)));
        var transaction = transactions.saveAndFlush(new FinancialTransaction(parsed.walletId(), input.categoryCode(),
                input.type(), amount, parsed.date(), input.note(), input.source()));
        return queries.detail(owner, transaction.getId());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransactionResponse update(Long owner, Long id, UpdateTransactionRequest input) {
        Long target = RequestValues.id(input.walletId());
        LocalDate date = DateValues.date(input.occurredOn());
        Long original = transactions.ownedWalletId(owner, id).orElseThrow(TransactionQueryService::notFound);
        var locked = wallets.lockActiveOwned(owner, List.of(original, target));
        var transaction = lockAndRecheck(id, original, input.version());
        validateDate(date);
        categories.requireActive(input.categoryCode(), CategoryType.valueOf(input.type().name()));
        BigDecimal amount = new BigDecimal(input.amount());
        Map<Long, BigDecimal> deltas = new HashMap<>();
        deltas.merge(original, signed(transaction.getType(), transaction.getAmount()).negate(), BigDecimal::add);
        deltas.merge(target, signed(input.type(), amount), BigDecimal::add);
        balances.checkChanges(owner, locked, deltas);
        transaction.replace(target, input.categoryCode(), input.type(), amount, date, input.note());
        transactions.flush();
        return queries.detail(owner, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Long owner, Long id, long version) {
        Long original = transactions.ownedWalletId(owner, id).orElseThrow(TransactionQueryService::notFound);
        var locked = wallets.lockActiveOwned(owner, List.of(original));
        var transaction = lockAndRecheck(id, original, version);
        balances.checkChanges(owner, locked, Map.of(original, signed(transaction.getType(), transaction.getAmount()).negate()));
        transaction.softDelete(clock.instant().truncatedTo(ChronoUnit.MICROS));
        transactions.flush();
    }

    private FinancialTransaction lockAndRecheck(Long id, Long originalWallet, long version) {
        var transaction = transactions.lockLive(id).orElseThrow(TransactionQueryService::notFound);
        if (!transaction.getWalletId().equals(originalWallet) || transaction.getVersion() != version) {
            throw new ApiException(HttpStatus.CONFLICT, "STALE_RESOURCE", "Transaction changed. Reload before retrying.");
        }
        return transaction;
    }

    private void validateDate(LocalDate date) {
        if (date.isBefore(LocalDate.of(1900, 1, 1))) throw ApiException.invalidRequest();
        if (date.isAfter(LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh"))))) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "FUTURE_TRANSACTION_DATE", "Transaction date must not be in the future.");
        }
    }

    private BigDecimal signed(TransactionType type, BigDecimal amount) {
        return type == TransactionType.INCOME ? amount : amount.negate();
    }

    public record CreateTransaction(CreateTransactionRequest input, Long walletId, LocalDate date) { }
}
