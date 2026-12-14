package com.rinminh.backend_app.common.idempotency.entity;

import com.rinminh.backend_app.common.entity.GeneratedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Persistence mapping only. Services must enforce ownership and financial invariants. */
@Entity
@Table(name = "idempotency_requests")
public class IdempotencyRequest extends GeneratedIdEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "request_key", nullable = false, length = 36, updatable = false)
    private String requestKey;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "request_hash", nullable = false, length = 64, updatable = false)
    private String requestHash;

    @Column(name = "response_status", nullable = true)
    private Integer responseStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response_body", nullable = true)
    private Map<String, Object> responseBody;

    protected IdempotencyRequest() { }

    public IdempotencyRequest(Long userId, String requestKey, String requestHash, Integer responseStatus, Map<String, Object> responseBody) {
        this.userId = userId;
        this.requestKey = requestKey;
        this.requestHash = requestHash;
        this.responseStatus = responseStatus;
        this.responseBody = responseBody;
    }

    public Long getUserId() { return userId; }

    public String getRequestKey() { return requestKey; }

    public String getRequestHash() { return requestHash; }

    public Integer getResponseStatus() { return responseStatus; }

    public Map<String, Object> getResponseBody() { return responseBody; }

    public void complete(int status, Map<String, Object> body) {
        if (responseStatus != null || status < 200 || status >= 300 || body == null) {
            throw new IllegalStateException("Invalid idempotency completion.");
        }
        this.responseStatus = status;
        this.responseBody = body;
    }
}
