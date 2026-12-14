package com.rinminh.backend_app.saving.controller;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.util.RequestValues;
import com.rinminh.backend_app.saving.dto.request.CreateGoalEntryRequest;
import com.rinminh.backend_app.saving.dto.response.*;
import com.rinminh.backend_app.saving.service.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/goals/{id}/entries")
public class GoalEntryController {
    private final GoalService commands;
    private final GoalEntryService queries;
    public GoalEntryController(GoalService commands, GoalEntryService queries) { this.commands = commands; this.queries = queries; }
    @PostMapping
    public ResponseEntity<GoalEntryResponse> create(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreateGoalEntryRequest input, HttpServletRequest request) {
        RequestValues.query(request); GoalController.keyHeader(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(commands.entry(user.userId(), RequestValues.id(id), key, input));
    }
    @GetMapping
    public GoalEntryPageResponse list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id, HttpServletRequest request) {
        RequestValues.query(request, "page", "size");
        long page = request.getParameter("page") == null ? 0 : RequestValues.nonNegative(request.getParameter("page"));
        long size = request.getParameter("size") == null ? 20 : RequestValues.nonNegative(request.getParameter("size"));
        if (page > Integer.MAX_VALUE || size < 1 || size > 100) throw ApiException.invalidRequest();
        return queries.list(user.userId(), RequestValues.id(id), (int) page, (int) size);
    }
}
