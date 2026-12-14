package com.rinminh.backend_app.saving.controller;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.util.RequestValues;
import com.rinminh.backend_app.saving.dto.request.*;
import com.rinminh.backend_app.saving.dto.response.*;
import com.rinminh.backend_app.saving.service.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/goals")
public class GoalController {
    private final GoalService commands;
    private final GoalWriteService writes;
    private final GoalQueryService queries;
    public GoalController(GoalService commands, GoalWriteService writes, GoalQueryService queries) {
        this.commands = commands; this.writes = writes; this.queries = queries;
    }
    @PostMapping
    public ResponseEntity<GoalResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreateGoalRequest input, HttpServletRequest request) {
        RequestValues.query(request); keyHeader(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(commands.create(user.userId(), key, input));
    }
    @GetMapping
    public GoalListResponse list(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request) {
        RequestValues.query(request, "includeArchived");
        String archived = request.getParameter("includeArchived");
        if (archived != null && !archived.equals("true") && !archived.equals("false")) throw ApiException.invalidRequest();
        return queries.list(user.userId(), "true".equals(archived));
    }
    @GetMapping("/{id}")
    public GoalResponse detail(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id, HttpServletRequest request) {
        RequestValues.query(request); return queries.detail(user.userId(), RequestValues.id(id));
    }
    @PatchMapping("/{id}")
    public GoalResponse update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id,
            @Valid @RequestBody UpdateGoalRequest input, HttpServletRequest request) {
        RequestValues.query(request); return writes.update(user.userId(), RequestValues.id(id), input);
    }
    @PostMapping("/{id}/archive")
    public GoalResponse archive(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id,
            @Valid @RequestBody ArchiveGoalRequest input, HttpServletRequest request) {
        RequestValues.query(request); return writes.archive(user.userId(), RequestValues.id(id), input);
    }
    @PostMapping("/{id}/restore")
    public GoalResponse restore(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id,
            @Valid @RequestBody RestoreGoalRequest input, HttpServletRequest request) {
        RequestValues.query(request); return writes.restore(user.userId(), RequestValues.id(id), input);
    }
    static void keyHeader(HttpServletRequest request) {
        if (java.util.Collections.list(request.getHeaders("Idempotency-Key")).size() != 1) throw ApiException.invalidRequest();
    }
}
