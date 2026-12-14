package com.rinminh.backend_app.admin.dto.request;

import com.rinminh.backend_app.admin.enums.AdminAuditAction;
import java.time.Instant;

public record AdminAuditQuery(int page, int size, Long actorId, Long targetUserId, AdminAuditAction action,
        Instant from, Instant to) { }
