package com.rinminh.backend_app.report.repository;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

/** Read-only projections. Never join entries/transfers into transaction sums. */
@Repository
public class ReportRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public ReportRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record MonthTotals(BigDecimal income, BigDecimal expense) { }
    public record CategoryTotal(String code, String label, BigDecimal amount) { }
    private static final String FROM = " FROM transactions t JOIN wallets w ON w.id=t.wallet_id"
            + " WHERE w.user_id=:owner AND t.deleted_at IS NULL AND t.occurred_on>=:start AND t.occurred_on<=:end";

    private MapSqlParameterSource parameters(Long owner, YearMonth month, Long wallet) {
        return new MapSqlParameterSource("owner", owner).addValue("start", month.atDay(1))
                .addValue("end", month.atEndOfMonth()).addValue("wallet", wallet);
    }
    public MonthTotals totals(Long owner, YearMonth month, Long wallet) {
        String sql = "SELECT COALESCE(SUM(CASE WHEN t.type='INCOME' THEN t.amount ELSE 0 END),0) AS income,"
                + " COALESCE(SUM(CASE WHEN t.type='EXPENSE' THEN t.amount ELSE 0 END),0) AS expense" + FROM
                + (wallet == null ? "" : " AND t.wallet_id=:wallet");
        return jdbc.queryForObject(sql, parameters(owner, month, wallet),
                (r,n) -> new MonthTotals(r.getBigDecimal("income"), r.getBigDecimal("expense")));
    }
    public List<CategoryTotal> expenses(Long owner, YearMonth month, Long wallet) {
        String sql = "SELECT t.category_code, c.label, SUM(t.amount) AS amount"
                + " FROM transactions t JOIN wallets w ON w.id=t.wallet_id JOIN categories c ON c.code=t.category_code"
                + " WHERE w.user_id=:owner AND t.deleted_at IS NULL AND t.type='EXPENSE'"
                + " AND t.occurred_on>=:start AND t.occurred_on<=:end"
                + (wallet == null ? "" : " AND t.wallet_id=:wallet")
                + " GROUP BY t.category_code,c.label ORDER BY amount DESC,t.category_code ASC";
        return jdbc.query(sql, parameters(owner, month, wallet),
                (r,n) -> new CategoryTotal(r.getString("category_code"), r.getString("label"), r.getBigDecimal("amount")));
    }
}
