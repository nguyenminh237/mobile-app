package com.rinminh.backend_app.wallet.repository;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

/** Read-only cross-module aggregate; separate subqueries avoid multiplying ledger rows. */
@Repository
public class WalletBalanceRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public WalletBalanceRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Totals(BigDecimal balance, BigDecimal allocated) { }

    public Map<Long, Totals> totals(Long owner, List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        String sql = """
                SELECT w.id,
                  w.opening_balance
                  + COALESCE((SELECT SUM(CASE t.type WHEN 'INCOME' THEN t.amount ELSE -t.amount END)
                      FROM transactions t WHERE t.wallet_id=w.id AND t.deleted_at IS NULL),0)
                  + COALESCE((SELECT SUM(t.amount) FROM transfers t WHERE t.destination_wallet_id=w.id),0)
                  - COALESCE((SELECT SUM(t.amount) FROM transfers t WHERE t.source_wallet_id=w.id),0) AS balance,
                  COALESCE((SELECT SUM(CASE e.type WHEN 'ALLOCATE' THEN e.amount ELSE -e.amount END)
                      FROM goal_entries e JOIN savings_goals g ON g.id=e.goal_id WHERE g.wallet_id=w.id),0) AS allocated
                FROM wallets w WHERE w.user_id=:owner AND w.id IN (:ids)
                """;
        Map<Long, Totals> result = new HashMap<>();
        jdbc.query(sql, new MapSqlParameterSource("owner", owner).addValue("ids", ids),
                (org.springframework.jdbc.core.RowCallbackHandler) row -> result.put(row.getLong("id"),
                        new Totals(row.getBigDecimal("balance"), row.getBigDecimal("allocated"))));
        return result;
    }
}
