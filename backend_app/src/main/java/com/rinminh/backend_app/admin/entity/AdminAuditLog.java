package com.rinminh.backend_app.admin.entity;

import com.rinminh.backend_app.common.entity.GeneratedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "admin_audit_logs")
public class AdminAuditLog extends GeneratedIdEntity {
    @Column(name = "actor_user_id", nullable = false) private Long actorUserId;
    @Column(name = "target_user_id") private Long targetUserId;
    @Column(nullable = false, length = 32) private String action;
    @Column(length = 500) private String reason;
    @Column(name = "previous_status", length = 16) private String previousStatus;
    @Column(name = "new_status", length = 16) private String newStatus;
    @Column(name = "trace_id", length = 128) private String traceId;
    protected AdminAuditLog() { }
    public static AdminAuditLog statusChange(Long actorId, Long targetId,
            com.rinminh.backend_app.user.enums.UserStatus previous,
            com.rinminh.backend_app.user.enums.UserStatus next, String reason, String traceId) {
        var entry = new AdminAuditLog();
        entry.actorUserId = actorId; entry.targetUserId = targetId;
        entry.action = next == com.rinminh.backend_app.user.enums.UserStatus.LOCKED ? "USER_LOCKED" : "USER_UNLOCKED";
        entry.previousStatus = previous.name(); entry.newStatus = next.name();
        entry.reason = reason; entry.traceId = traceId;
        return entry;
    }
    public static AdminAuditLog bootstrapGrant(Long userId) {
        var entry = new AdminAuditLog();
        entry.actorUserId = userId; entry.targetUserId = userId;
        entry.action = "ADMIN_GRANTED";
        entry.reason = "Local operational bootstrap; not an authenticated web action.";
        return entry;
    }
}
