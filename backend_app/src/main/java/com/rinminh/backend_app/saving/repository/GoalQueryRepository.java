package com.rinminh.backend_app.saving.repository;

import com.rinminh.backend_app.saving.dto.response.*;
import com.rinminh.backend_app.saving.enums.GoalEntryType;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

/** Read projections only; sums are separate from wallet aggregation to avoid join multiplication. */
@Repository
public class GoalQueryRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public GoalQueryRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Map<Long, BigDecimal> currentAmounts(Long owner, List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        var params = new MapSqlParameterSource("owner", owner).addValue("ids", ids);
        Map<Long, BigDecimal> totals = new HashMap<>();
        jdbc.query("SELECT g.id, COALESCE(SUM(CASE WHEN e.type='ALLOCATE' THEN e.amount ELSE -e.amount END),0) AS current_amount"
                + " FROM savings_goals g JOIN wallets w ON w.id=g.wallet_id LEFT JOIN goal_entries e ON e.goal_id=g.id"
                + " WHERE g.user_id=:owner AND w.user_id=:owner AND g.id IN (:ids) GROUP BY g.id", params,
                r -> { totals.put(r.getLong("id"), r.getBigDecimal("current_amount")); });
        return totals;
    }

    public GoalEntryPageResponse entries(Long owner, Long goal, int page, int size) {
        var params = new MapSqlParameterSource("owner", owner).addValue("goal", goal);
        String from = " FROM goal_entries e JOIN savings_goals g ON g.id=e.goal_id JOIN wallets w ON w.id=g.wallet_id"
                + " WHERE g.user_id=:owner AND w.user_id=:owner AND g.id=:goal";
        long total = jdbc.queryForObject("SELECT COUNT(*)" + from, params, Long.class);
        params.addValue("limit", size).addValue("offset", (long) page * size);
        var items = jdbc.query("SELECT e.*, g.wallet_id" + from + " ORDER BY e.created_at DESC,e.id DESC LIMIT :limit OFFSET :offset", params,
                (r,n) -> new GoalEntryResponse(Long.toString(r.getLong("id")), Long.toString(r.getLong("goal_id")),
                        Long.toString(r.getLong("wallet_id")), GoalEntryType.valueOf(r.getString("type")),
                        r.getBigDecimal("amount").toPlainString(), r.getString("note"),
                        r.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)));
        return new GoalEntryPageResponse(items, page, size, Long.toString(total), Math.toIntExact((total+size-1)/size));
    }
}
