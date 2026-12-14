package com.rinminh.backend_app.category.entity;

import com.rinminh.backend_app.category.enums.CategoryType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Persistence mapping only. Services must enforce ownership and financial invariants. */
@Entity
@Table(name = "categories")
public class Category {

    @Id
    @Column(name = "code", nullable = false, length = 40, updatable = false)
    private String code;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "type", nullable = false, length = 10)
    private CategoryType type;

    @Column(name = "label", nullable = false, length = 80)
    private String label;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @Column(name = "active", nullable = false)
    private boolean active;

    protected Category() { }

    public Category(String code, CategoryType type, String label, int displayOrder, boolean active) {
        this.code = code;
        this.type = type;
        this.label = label;
        this.displayOrder = displayOrder;
        this.active = active;
    }

    public String getCode() { return code; }

    public CategoryType getType() { return type; }

    public String getLabel() { return label; }

    public int getDisplayOrder() { return displayOrder; }

    public boolean isActive() { return active; }
}
