package com.rinminh.backend_app.auth.entity;

import com.rinminh.backend_app.common.entity.CreationTimestampedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Persistence mapping only. Services must enforce ownership and financial invariants. */
@Entity
@Table(name = "auth_sessions")
public class AuthSession extends CreationTimestampedEntity {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "id", nullable = false, length = 36, updatable = false)
    private String id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "expires_at", nullable = false, columnDefinition = "datetime(6)")
    private Instant expiresAt;

    @Column(name = "revoked_at", nullable = true, columnDefinition = "datetime(6)")
    private Instant revokedAt;

    @Column(name = "last_used_at", nullable = false, columnDefinition = "datetime(6)")
    private Instant lastUsedAt;

    protected AuthSession() { }

    public AuthSession(String id, Long userId, Instant expiresAt, Instant lastUsedAt) {
        this.id = id;
        this.userId = userId;
        this.expiresAt = expiresAt;
        this.lastUsedAt = lastUsedAt;
    }

    public String getId() { return id; }

    public Long getUserId() { return userId; }

    public Instant getExpiresAt() { return expiresAt; }

    public Instant getRevokedAt() { return revokedAt; }

    public Instant getLastUsedAt() { return lastUsedAt; }

    public void revoke(Instant now) { if (revokedAt == null) revokedAt = now; }

    public void markUsed(Instant now) { lastUsedAt = now; }
}
