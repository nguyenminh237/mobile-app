package com.rinminh.backend_app.recurring;

import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.util.DateValues;
import com.rinminh.backend_app.common.util.RequestValues;
import com.rinminh.backend_app.transaction.dto.request.CreateTransactionRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/recurring-expenses")
public class RecurringExpenseController {
    private final RecurringExpenseService schedules;

    public RecurringExpenseController(RecurringExpenseService schedules) { this.schedules = schedules; }

    @GetMapping
    public RecurringExpenseService.Schedule list(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request) {
        RequestValues.query(request);
        return schedules.list(user.userId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RecurringExpenseService.Receipt create(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody RecurringExpenseService.RuleInput input) {
        RequestValues.query(request);
        return schedules.create(user.userId(), key, input);
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request, @PathVariable String id,
            @Valid @RequestBody RecurringExpenseService.RuleInput input) {
        RequestValues.query(request);
        schedules.update(user.userId(), RequestValues.id(id), input);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void stop(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request, @PathVariable String id) {
        RequestValues.query(request);
        schedules.stop(user.userId(), RequestValues.id(id));
    }

    @PostMapping("/{id}/occurrences/{dueOn}/confirm")
    public RecurringExpenseService.Confirmation confirm(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request,
            @PathVariable String id, @PathVariable String dueOn, @Valid @RequestBody CreateTransactionRequest input) {
        RequestValues.query(request);
        return schedules.confirm(user.userId(), RequestValues.id(id), DateValues.date(dueOn), input);
    }

    @PostMapping("/{id}/occurrences/{dueOn}/skip")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void skip(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request, @PathVariable String id, @PathVariable String dueOn) {
        RequestValues.query(request);
        schedules.skip(user.userId(), RequestValues.id(id), DateValues.date(dueOn));
    }
}
