package com.rinminh.backend_app.transaction.entity;

import com.rinminh.backend_app.common.entity.VersionedEntity;
import com.rinminh.backend_app.transaction.enums.TransactionSource;
import com.rinminh.backend_app.transaction.enums.TransactionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Persistence mapping only. Services must enforce ownership and financial invariants. */
@Entity
@Table(name = "transactions")
public class FinancialTransaction extends VersionedEntity {

    @Column(name = "wallet_id", nullable = false)
    private Long walletId;

    @Column(name = "category_code", nullable = false, length = 40)
    private String categoryCode;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "type", nullable = false, length = 10)
    private TransactionType type;

    @Digits(integer = 19, fraction = 0)
    @DecimalMin(value = "0", inclusive = false)
    @Column(name = "amount", nullable = false, precision = 19, scale = 0)
    private BigDecimal amount;

    @Column(name = "occurred_on", nullable = false)
    private LocalDate occurredOn;

    @Column(name = "note", nullable = true, length = 255)
    private String note;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "source", nullable = false, length = 10, updatable = false)
    private TransactionSource source;

    @Column(name = "deleted_at", nullable = true, columnDefinition = "datetime(6)")
    private Instant deletedAt;

    protected FinancialTransaction() { }

    public FinancialTransaction(Long walletId, String categoryCode, TransactionType type, BigDecimal amount, LocalDate occurredOn, String note, TransactionSource source) {
        this.walletId = walletId;
        this.categoryCode = categoryCode;
        this.type = type;
        this.amount = amount;
        this.occurredOn = occurredOn;
        this.note = note;
        this.source = source;
    }

    public Long getWalletId() { return walletId; }

    public String getCategoryCode() { return categoryCode; }

    public TransactionType getType() { return type; }

    public BigDecimal getAmount() { return amount; }

    public LocalDate getOccurredOn() { return occurredOn; }

    public String getNote() { return note; }

    public TransactionSource getSource() { return source; }

    public Instant getDeletedAt() { return deletedAt; }

    public void replace(Long walletId, String categoryCode, TransactionType type, BigDecimal amount,
            LocalDate occurredOn, String note) {
        this.walletId = walletId; this.categoryCode = categoryCode; this.type = type;
        this.amount = amount; this.occurredOn = occurredOn; this.note = note;
    }

    public void softDelete(Instant now) { this.deletedAt = now; }
}
