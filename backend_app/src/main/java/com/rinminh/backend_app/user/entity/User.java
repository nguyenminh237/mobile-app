package com.rinminh.backend_app.user.entity;

import com.rinminh.backend_app.common.entity.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Enumerated;
import jakarta.persistence.EnumType;
import com.rinminh.backend_app.user.enums.UserRole;
import com.rinminh.backend_app.user.enums.UserStatus;

/** Persistence mapping only. Services must enforce ownership and financial invariants. */
@Entity
@Table(name = "users")
public class User extends VersionedEntity {

    @Column(name = "email", nullable = false, length = 254)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private UserRole role = UserRole.USER;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private UserStatus status = UserStatus.ACTIVE;

    protected User() { }

    public User(String email, String passwordHash, String displayName) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.displayName = displayName;
    }

    public String getEmail() { return email; }

    public String getPasswordHash() { return passwordHash; }

    public String getDisplayName() { return displayName; }

    public UserRole getRole() { return role; }
    public UserStatus getStatus() { return status; }
    public void grantAdmin() { role = UserRole.ADMIN; }
    public void changeStatus(UserStatus status) { this.status = java.util.Objects.requireNonNull(status); }
}
