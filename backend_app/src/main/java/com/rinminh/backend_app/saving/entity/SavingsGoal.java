package com.rinminh.backend_app.saving.entity;

import com.rinminh.backend_app.common.entity.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Wallet is immutable; services enforce ownership, locking and financial invariants. */
@Entity
@Table(name = "savings_goals")
public class SavingsGoal extends VersionedEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "wallet_id", nullable = false, updatable = false)
    private Long walletId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Digits(integer = 19, fraction = 0)
    @DecimalMin(value = "0", inclusive = false)
    @Column(name = "target_amount", nullable = false, precision = 19, scale = 0)
    private BigDecimal targetAmount;

    @Column(name = "deadline", nullable = false)
    private LocalDate deadline;

    @Column(name = "archived_at", nullable = true, columnDefinition = "datetime(6)")
    private Instant archivedAt;

    protected SavingsGoal() { }

    public SavingsGoal(Long userId, Long walletId, String name, BigDecimal targetAmount, LocalDate deadline) {
        this.userId = userId;
        this.walletId = walletId;
        this.name = name;
        this.targetAmount = targetAmount;
        this.deadline = deadline;
    }

    public Long getUserId() { return userId; }

    public Long getWalletId() { return walletId; }

    public String getName() { return name; }

    public BigDecimal getTargetAmount() { return targetAmount; }

    public LocalDate getDeadline() { return deadline; }

    public Instant getArchivedAt() { return archivedAt; }

    public void replace(String name, BigDecimal targetAmount, LocalDate deadline) {
        this.name = name; this.targetAmount = targetAmount; this.deadline = deadline;
    }

    public void archive(Instant at) { this.archivedAt = at; }

    public void restore() { this.archivedAt = null; }
}
