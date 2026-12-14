package com.rinminh.backend_app.admin.dto.response;

import com.rinminh.backend_app.admin.enums.AdminAuditAction;
import com.rinminh.backend_app.user.enums.UserStatus;
import java.time.Instant;

public record AdminAuditResponse(String id, String actorId, String targetUserId, AdminAuditAction action,
        String reason, UserStatus previousStatus, UserStatus newStatus, String traceId, Instant createdAt) {
    @Override public String toString() { return "AdminAuditResponse[redacted]"; }
}
