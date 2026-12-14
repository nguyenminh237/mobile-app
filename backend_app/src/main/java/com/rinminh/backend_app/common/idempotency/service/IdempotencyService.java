package com.rinminh.backend_app.common.idempotency.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.idempotency.entity.IdempotencyRequest;
import com.rinminh.backend_app.common.idempotency.repository.IdempotencyRepository;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class IdempotencyService {
    private final IdempotencyRepository requests;
    private final ObjectMapper json;
    public IdempotencyService(IdempotencyRepository requests, ObjectMapper json) {
        this.requests = requests;
        this.json = json;
    }

    public String key(String raw) {
        if (raw == null || !raw.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}")) {
            throw ApiException.invalidRequest();
        }
        return raw.toLowerCase(Locale.ROOT);
    }

    public String fingerprint(String method, String path, Object normalizedPayload) {
        // Command DTOs are flat; constructors normalize values before sorted JSON serialization.
        var tree = json.convertValue(normalizedPayload, new TypeReference<TreeMap<String, Object>>() { });
        try {
            byte[] bytes = (method + "\n" + path + "\n" + json.writeValueAsString(tree)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        }
        catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException("Cannot hash request.", ex); }
        catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException("SHA-256 unavailable.", ex); }
    }

    @Transactional(readOnly = true)
    public <T> Optional<T> replay(Long owner, String key, String hash, int status, Class<T> type) {
        return requests.findByUserIdAndRequestKey(owner, key).map(row -> {
            if (!row.getRequestHash().equals(hash)) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "Key was used for a different request.");
            }
            if (!Objects.equals(row.getResponseStatus(), status) || row.getResponseBody() == null) {
                throw new IllegalStateException("Incomplete idempotency result.");
            }
            return json.convertValue(row.getResponseBody(), type);
        });
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public IdempotencyRequest reserve(Long owner, String key, String hash) {
        try { return requests.saveAndFlush(new IdempotencyRequest(owner, key, hash, null, null)); }
        catch (DataIntegrityViolationException ex) {
            for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
                if (cause instanceof java.sql.SQLException sql && sql.getErrorCode() == 1062
                        && sql.getMessage().contains("uk_idempotency_owner_key")) {
                    throw new IdempotencyCollisionException(ex);
                }
            }
            throw ex;
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(IdempotencyRequest row, int status, Object response) {
        row.complete(status, json.convertValue(response, new TypeReference<Map<String, Object>>() { }));
        requests.flush();
    }
}
