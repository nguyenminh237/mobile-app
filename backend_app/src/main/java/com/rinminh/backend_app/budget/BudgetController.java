package com.rinminh.backend_app.budget;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.util.DateValues;
import com.rinminh.backend_app.common.util.RequestValues;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/budgets")
public class BudgetController {
    private final BudgetService budgets;

    public BudgetController(BudgetService budgets) { this.budgets = budgets; }

    @GetMapping
    public BudgetService.MonthlyBudgets list(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request) {
        RequestValues.query(request, "month");
        return budgets.get(user.userId(), DateValues.month(request.getParameter("month")));
    }

    @PutMapping("/{month}/{categoryCode}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void put(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String month, @PathVariable String categoryCode,
            HttpServletRequest request, @Valid @RequestBody LimitInput input) {
        RequestValues.query(request);
        budgets.put(user.userId(), DateValues.month(month), category(categoryCode), new BigDecimal(input.limit()));
    }

    @DeleteMapping("/{month}/{categoryCode}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String month, @PathVariable String categoryCode,
            HttpServletRequest request) {
        RequestValues.query(request);
        budgets.delete(user.userId(), DateValues.month(month), category(categoryCode));
    }

    private static String category(String value) {
        if (!value.matches("[A-Z][A-Z0-9_]{0,31}")) throw ApiException.invalidRequest();
        return value;
    }

    public record LimitInput(@NotNull @Pattern(regexp = "[1-9][0-9]{0,14}") String limit) { }
}
