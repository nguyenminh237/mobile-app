package com.rinminh.backend_app.wallet.entity;

import com.rinminh.backend_app.common.entity.VersionedEntity;
import com.rinminh.backend_app.wallet.enums.WalletKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Persistence mapping only. Services must enforce ownership and financial invariants. */
@Entity
@Table(name = "wallets")
public class Wallet extends VersionedEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "name", nullable = false, length = 80)
    private String name;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "kind", nullable = false, length = 10, updatable = false)
    private WalletKind kind;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency = "VND";

    @Digits(integer = 19, fraction = 0)
    @DecimalMin(value = "0", inclusive = true)
    @Column(name = "opening_balance", nullable = false, updatable = false, precision = 19, scale = 0)
    private BigDecimal openingBalance;

    @Column(name = "closed_at", nullable = true, columnDefinition = "datetime(6)")
    private Instant closedAt;

    protected Wallet() { }

    public Wallet(Long userId, String name, WalletKind kind, BigDecimal openingBalance) {
        this.userId = userId;
        this.name = name;
        this.kind = kind;
        this.openingBalance = openingBalance;
    }

    public Long getUserId() { return userId; }

    public String getName() { return name; }

    public WalletKind getKind() { return kind; }

    public String getCurrency() { return currency; }

    public BigDecimal getOpeningBalance() { return openingBalance; }

    public Instant getClosedAt() { return closedAt; }

    public void rename(String name) { this.name = name; }

    public void close(Instant now) { this.closedAt = now; }
}
