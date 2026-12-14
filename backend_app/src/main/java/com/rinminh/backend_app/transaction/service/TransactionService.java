package com.rinminh.backend_app.transaction.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.idempotency.service.*;
import com.rinminh.backend_app.common.util.*;
import com.rinminh.backend_app.transaction.dto.request.*;
import com.rinminh.backend_app.transaction.dto.response.TransactionResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Facade remains outside the write proxy so a unique conflict rolls back before replay. */
@Service
public class TransactionService {
    private final TransactionWriteService writes;
    private final IdempotencyService idempotency;
    public TransactionService(TransactionWriteService writes, IdempotencyService idempotency) {
        this.writes = writes; this.idempotency = idempotency;
    }

    public TransactionResponse create(Long owner, String rawKey, CreateTransactionRequest input) {
        String key = idempotency.key(rawKey);
        var parsed = new TransactionWriteService.CreateTransaction(input, RequestValues.id(input.walletId()), DateValues.date(input.occurredOn()));
        String hash = idempotency.fingerprint("POST", "/api/v1/transactions", input);
        try { return writes.create(owner, key, hash, parsed); }
        catch (IdempotencyCollisionException ex) {
            return idempotency.replay(owner, key, hash, 201, TransactionResponse.class).orElseThrow(() ->
                    new ApiException(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION", "Retry the same request."));
        }
    }

    public TransactionResponse update(Long owner, Long id, UpdateTransactionRequest input) { return writes.update(owner, id, input); }
    public void delete(Long owner, Long id, long version) { writes.delete(owner, id, version); }
}
