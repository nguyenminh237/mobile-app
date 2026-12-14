package com.rinminh.backend_app.transfer.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.idempotency.service.*;
import com.rinminh.backend_app.common.util.*;
import com.rinminh.backend_app.transfer.dto.request.CreateTransferRequest;
import com.rinminh.backend_app.transfer.dto.response.TransferResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class TransferService {
    private final TransferWriteService writes;
    private final IdempotencyService idempotency;
    public TransferService(TransferWriteService writes, IdempotencyService idempotency) {
        this.writes = writes; this.idempotency = idempotency;
    }

    // Outside the write transaction: replay only after a conflicting reservation has rolled back.
    public TransferResponse create(Long owner, String rawKey, CreateTransferRequest input) {
        String key = idempotency.key(rawKey);
        Long source = RequestValues.id(input.sourceWalletId());
        Long destination = RequestValues.id(input.destinationWalletId());
        if (source.equals(destination)) throw ApiException.invalidRequest();
        var date = DateValues.date(input.occurredOn());
        String hash = idempotency.fingerprint("POST", "/api/v1/transfers", input);
        try { return writes.create(owner, key, hash, input, source, destination, date); }
        catch (IdempotencyCollisionException ex) {
            return idempotency.replay(owner, key, hash, 201, TransferResponse.class).orElseThrow(() ->
                    new ApiException(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION", "Retry the same request."));
        }
    }
}
