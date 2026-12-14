package com.rinminh.backend_app.report.controller;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.util.LedgerQuery;
import com.rinminh.backend_app.report.dto.response.ActivityPageResponse;
import com.rinminh.backend_app.report.enums.ActivityKind;
import com.rinminh.backend_app.report.service.ActivityService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/activities")
public class ActivityController {
    private final ActivityService activities;
    public ActivityController(ActivityService activities) { this.activities = activities; }

    @GetMapping
    public ActivityPageResponse list(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request) {
        var query = LedgerQuery.parse(request, "kind");
        ActivityKind kind = null;
        if (request.getParameter("kind") != null) {
            try { kind = ActivityKind.valueOf(request.getParameter("kind")); }
            catch (IllegalArgumentException ex) { throw ApiException.invalidRequest(); }
        }
        return activities.list(user.userId(), query, kind);
    }
}
