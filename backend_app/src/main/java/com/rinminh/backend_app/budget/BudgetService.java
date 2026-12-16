package com.rinminh.backend_app.budget;

import com.rinminh.backend_app.category.enums.CategoryType;
import com.rinminh.backend_app.category.service.CategoryService;
import com.rinminh.backend_app.report.repository.ReportRepository;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BudgetService {
    private final NamedParameterJdbcTemplate jdbc;
    private final ReportRepository reports;
    private final CategoryService categories;

    public BudgetService(NamedParameterJdbcTemplate jdbc, ReportRepository reports, CategoryService categories) {
        this.jdbc = jdbc;
        this.reports = reports;
        this.categories = categories;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MonthlyBudgets get(Long owner, YearMonth month) {
        var limits = jdbc.query("""
                SELECT b.category_code, c.label, b.limit_amount
                FROM monthly_budgets b JOIN categories c ON c.code = b.category_code
                WHERE b.user_id = :owner AND b.budget_month = :month
                ORDER BY c.display_order, b.category_code
                """, Map.of("owner", owner, "month", month.atDay(1)),
                (row, number) -> new Limit(row.getString("category_code"), row.getString("label"), row.getBigDecimal("limit_amount")));
        if (limits.isEmpty()) return new MonthlyBudgets(month.toString(), List.of());
        var expenses = reports.expenses(owner, month, null).stream().collect(Collectors.toMap(
                ReportRepository.CategoryTotal::code, ReportRepository.CategoryTotal::amount));
        return new MonthlyBudgets(month.toString(), limits.stream().map(limit -> {
            var spent = expenses.getOrDefault(limit.code(), BigDecimal.ZERO);
            return new Budget(limit.code(), limit.label(), limit.amount().toPlainString(), spent.toPlainString(),
                    limit.amount().subtract(spent).toPlainString());
        }).toList());
    }

    @Transactional
    public void put(Long owner, YearMonth month, String category, BigDecimal limit) {
        categories.requireActive(category, CategoryType.EXPENSE);
        jdbc.update("""
                INSERT INTO monthly_budgets (user_id, budget_month, category_code, limit_amount)
                VALUES (:owner, :month, :category, :limit)
                ON DUPLICATE KEY UPDATE limit_amount = :limit
                """, Map.of("owner", owner, "month", month.atDay(1), "category", category, "limit", limit));
    }

    @Transactional
    public void delete(Long owner, YearMonth month, String category) {
        jdbc.update("DELETE FROM monthly_budgets WHERE user_id = :owner AND budget_month = :month AND category_code = :category",
                Map.of("owner", owner, "month", month.atDay(1), "category", category));
    }

    private record Limit(String code, String label, BigDecimal amount) { }
    public record Budget(String categoryCode, String categoryLabel, String limit, String spent, String remaining) { }
    public record MonthlyBudgets(String month, List<Budget> items) { }
}
