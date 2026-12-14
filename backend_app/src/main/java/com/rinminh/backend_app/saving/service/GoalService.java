package com.rinminh.backend_app.saving.service;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.idempotency.service.*;
import com.rinminh.backend_app.common.util.RequestValues;
import com.rinminh.backend_app.saving.dto.request.*;
import com.rinminh.backend_app.saving.dto.response.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Nontransactional facade: a reservation collision must finish rollback before replay. */
@Service
public class GoalService {
    private final GoalWriteService writes;
    private final IdempotencyService idempotency;
    public GoalService(GoalWriteService writes, IdempotencyService idempotency) { this.writes = writes; this.idempotency = idempotency; }

    public GoalResponse create(Long owner, String rawKey, CreateGoalRequest input) {
        String key = idempotency.key(rawKey);
        RequestValues.id(input.walletId());
        String hash = idempotency.fingerprint("POST", "/api/v1/goals", input);
        try { return writes.create(owner, key, hash, input); }
        catch (IdempotencyCollisionException ex) { return idempotency.replay(owner, key, hash, 201, GoalResponse.class).orElseThrow(GoalService::retry); }
    }

    public GoalEntryResponse entry(Long owner, Long id, String rawKey, CreateGoalEntryRequest input) {
        String key = idempotency.key(rawKey);
        String hash = idempotency.fingerprint("POST", "/api/v1/goals/"+id+"/entries", input);
        try { return writes.entry(owner, id, key, hash, input); }
        catch (IdempotencyCollisionException ex) { return idempotency.replay(owner, key, hash, 201, GoalEntryResponse.class).orElseThrow(GoalService::retry); }
    }
    private static ApiException retry() { return new ApiException(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION", "Retry the same request."); }
}
