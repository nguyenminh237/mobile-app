package com.rinminh.backend_app.admin.service;

import com.rinminh.backend_app.admin.dto.request.AdminStatusRequest;
import com.rinminh.backend_app.admin.dto.response.AdminUserResponse;
import com.rinminh.backend_app.admin.entity.AdminAuditLog;
import com.rinminh.backend_app.admin.repository.AdminAuditRepository;
import com.rinminh.backend_app.auth.service.AuthSessionService;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.user.enums.UserStatus;
import com.rinminh.backend_app.user.service.UserAdminStatusService;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class AdminStatusService {
    private final UserAdminStatusService users;
    private final AuthSessionService sessions;
    private final AdminAuditRepository audit;
    public AdminStatusService(UserAdminStatusService users, AuthSessionService sessions, AdminAuditRepository audit) {
        this.users=users; this.sessions=sessions; this.audit=audit;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public AdminUserResponse change(AuthenticatedUser actor, Long target, AdminStatusRequest request, UserStatus desired) {
        long version=request.parsedVersion(); String reason=request.normalizedReason();
        var change=users.change(actor.userId(),target,version,desired);
        // User locks are held; logout/refresh cannot invalidate actor's session concurrently with this check.
        sessions.requireActive(actor.userId(),actor.sessionId());
        if(desired==UserStatus.LOCKED) sessions.revokeAllForUser(target);
        audit.save(AdminAuditLog.statusChange(actor.userId(),target,change.previousStatus(),change.newStatus(),reason,MDC.get("traceId")));
        return AdminUserResponse.of(users.flushSnapshot(target));
    }
}
