package com.rinminh.backend_app.saving.entity;

import com.rinminh.backend_app.common.entity.GeneratedIdEntity;
import com.rinminh.backend_app.saving.enums.GoalEntryType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Persistence mapping only. Services must enforce ownership and financial invariants. */
@Entity
@Table(name = "goal_entries")
public class GoalEntry extends GeneratedIdEntity {

    @Column(name = "goal_id", nullable = false, updatable = false)
    private Long goalId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "type", nullable = false, length = 10, updatable = false)
    private GoalEntryType type;

    @Digits(integer = 19, fraction = 0)
    @DecimalMin(value = "0", inclusive = false)
    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 0)
    private BigDecimal amount;

    @Column(name = "note", nullable = true, length = 255, updatable = false)
    private String note;

    protected GoalEntry() { }

    public GoalEntry(Long goalId, GoalEntryType type, BigDecimal amount, String note) {
        this.goalId = goalId;
        this.type = type;
        this.amount = amount;
        this.note = note;
    }

    public Long getGoalId() { return goalId; }

    public GoalEntryType getType() { return type; }

    public BigDecimal getAmount() { return amount; }

    public String getNote() { return note; }
}
