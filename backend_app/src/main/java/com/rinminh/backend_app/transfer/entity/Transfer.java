package com.rinminh.backend_app.transfer.entity;

import com.rinminh.backend_app.common.entity.GeneratedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Persistence mapping only. Services must enforce ownership and financial invariants. */
@Entity
@Table(name = "transfers")
public class Transfer extends GeneratedIdEntity {

    @Column(name = "source_wallet_id", nullable = false, updatable = false)
    private Long sourceWalletId;

    @Column(name = "destination_wallet_id", nullable = false, updatable = false)
    private Long destinationWalletId;

    @Digits(integer = 19, fraction = 0)
    @DecimalMin(value = "0", inclusive = false)
    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 0)
    private BigDecimal amount;

    @Column(name = "occurred_on", nullable = false, updatable = false)
    private LocalDate occurredOn;

    @Column(name = "note", nullable = true, length = 255, updatable = false)
    private String note;

    protected Transfer() { }

    public Transfer(Long sourceWalletId, Long destinationWalletId, BigDecimal amount, LocalDate occurredOn, String note) {
        this.sourceWalletId = sourceWalletId;
        this.destinationWalletId = destinationWalletId;
        this.amount = amount;
        this.occurredOn = occurredOn;
        this.note = note;
    }

    public Long getSourceWalletId() { return sourceWalletId; }

    public Long getDestinationWalletId() { return destinationWalletId; }

    public BigDecimal getAmount() { return amount; }

    public LocalDate getOccurredOn() { return occurredOn; }

    public String getNote() { return note; }
}
