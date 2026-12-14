package com.rinminh.backend_app.transfer.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.idempotency.service.IdempotencyService;
import com.rinminh.backend_app.transfer.dto.request.CreateTransferRequest;
import com.rinminh.backend_app.transfer.dto.response.TransferResponse;
import com.rinminh.backend_app.transfer.entity.Transfer;
import com.rinminh.backend_app.transfer.repository.TransferRepository;
import com.rinminh.backend_app.wallet.service.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class TransferWriteService {
    private final TransferRepository transfers;
    private final WalletAccessService wallets;
    private final WalletBalanceService balances;
    private final IdempotencyService idempotency;
    private final Clock clock;

    public TransferWriteService(TransferRepository transfers, WalletAccessService wallets,
            WalletBalanceService balances, IdempotencyService idempotency, Clock clock) {
        this.transfers = transfers; this.wallets = wallets; this.balances = balances;
        this.idempotency = idempotency; this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransferResponse create(Long owner, String key, String hash, CreateTransferRequest input,
            Long source, Long destination, LocalDate date) {
        var replay = idempotency.replay(owner, key, hash, 201, TransferResponse.class);
        if (replay.isPresent()) return replay.get();
        var reservation = idempotency.reserve(owner, key, hash);
        var locked = wallets.lockActiveOwned(owner, List.of(source, destination));
        if (date.isBefore(LocalDate.of(1900, 1, 1))) throw ApiException.invalidRequest();
        if (date.isAfter(LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh"))))) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "FUTURE_TRANSACTION_DATE", "Transfer date must not be in the future.");
        }
        var amount = new BigDecimal(input.amount());
        balances.checkChanges(owner, locked, Map.of(source, amount.negate(), destination, amount));
        var transfer = transfers.saveAndFlush(new Transfer(source, destination, amount, date, input.note()));
        var response = new TransferResponse(transfer.getId().toString(), source.toString(), destination.toString(),
                amount.toPlainString(), date, transfer.getNote(), transfer.getCreatedAt());
        idempotency.complete(reservation, 201, response);
        return response;
    }
}
