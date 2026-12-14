package com.rinminh.backend_app.admin.controller;

import com.rinminh.backend_app.admin.dto.request.AdminStatusRequest;
import com.rinminh.backend_app.admin.dto.response.*;
import com.rinminh.backend_app.admin.service.*;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.util.RequestValues;
import com.rinminh.backend_app.user.enums.UserStatus;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {
    private final AdminQueryService queries;
    private final AdminStatusService statuses;
    public AdminController(AdminQueryService queries, AdminStatusService statuses) { this.queries=queries; this.statuses=statuses; }
    @GetMapping("/me")
    public AdminUserResponse me(@AuthenticationPrincipal AuthenticatedUser actor, HttpServletRequest request) {
        RequestValues.query(request); AdminRequestValues.noBody(request); return queries.me(actor);
    }
    @GetMapping("/dashboard")
    public AdminDashboardResponse dashboard(@AuthenticationPrincipal AuthenticatedUser actor, HttpServletRequest request) {
        RequestValues.query(request); AdminRequestValues.noBody(request); return queries.dashboard(actor);
    }
    @GetMapping("/users")
    public AdminPageResponse<AdminUserResponse> users(@AuthenticationPrincipal AuthenticatedUser actor, HttpServletRequest request) {
        return queries.users(actor,AdminRequestValues.users(request));
    }
    @GetMapping("/users/{id}")
    public AdminUserResponse detail(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable String id, HttpServletRequest request) {
        RequestValues.query(request); AdminRequestValues.noBody(request); return queries.detail(actor,RequestValues.id(id));
    }
    @PostMapping(value="/users/{id}/lock",consumes=MediaType.APPLICATION_JSON_VALUE)
    public AdminUserResponse lock(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable String id,
            @RequestBody AdminStatusRequest body, HttpServletRequest request) {
        RequestValues.query(request); return statuses.change(actor,RequestValues.id(id),body,UserStatus.LOCKED);
    }
    @PostMapping(value="/users/{id}/unlock",consumes=MediaType.APPLICATION_JSON_VALUE)
    public AdminUserResponse unlock(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable String id,
            @RequestBody AdminStatusRequest body, HttpServletRequest request) {
        RequestValues.query(request); return statuses.change(actor,RequestValues.id(id),body,UserStatus.ACTIVE);
    }
    @GetMapping("/audit-logs")
    public AdminPageResponse<AdminAuditResponse> audit(@AuthenticationPrincipal AuthenticatedUser actor, HttpServletRequest request) {
        return queries.audit(actor,AdminRequestValues.audit(request));
    }
}
