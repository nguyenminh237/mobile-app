package com.rinminh.backend_app.admin.service;

import com.rinminh.backend_app.admin.dto.request.*;
import com.rinminh.backend_app.admin.dto.response.*;
import com.rinminh.backend_app.admin.repository.AdminQueryRepository;
import com.rinminh.backend_app.auth.service.AuthSessionService;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.user.enums.UserRole;
import java.time.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
public class AdminQueryService {
    private final AdminQueryRepository queries;
    private final AuthSessionService sessions;
    private final Clock clock;
    public AdminQueryService(AdminQueryRepository queries, AuthSessionService sessions, Clock clock) {
        this.queries=queries; this.sessions=sessions; this.clock=clock;
    }
    private void requireAdmin(AuthenticatedUser actor) {
        if(sessions.requireActive(actor.userId(),actor.sessionId())!=UserRole.ADMIN)
            throw new ApiException(HttpStatus.FORBIDDEN,"ACCESS_DENIED","Access denied.");
    }
    public AdminUserResponse me(AuthenticatedUser actor) { requireAdmin(actor); return detailRow(actor.userId()); }
    public AdminUserResponse detail(AuthenticatedUser actor, Long id) { requireAdmin(actor); return detailRow(id); }
    private AdminUserResponse detailRow(Long id) {
        return queries.user(id).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND","Resource not found."));
    }
    public AdminDashboardResponse dashboard(AuthenticatedUser actor) {
        requireAdmin(actor);
        Instant asOf=clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        Instant start=asOf.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate().minusDays(6)
                .atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        return queries.dashboard(start,asOf);
    }
    public AdminPageResponse<AdminUserResponse> users(AuthenticatedUser actor, AdminUserQuery query) {
        requireAdmin(actor); return queries.users(query);
    }
    public AdminPageResponse<AdminAuditResponse> audit(AuthenticatedUser actor, AdminAuditQuery query) {
        requireAdmin(actor); return queries.audit(query);
    }
}
