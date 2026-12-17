package com.rinminh.backend_app.transaction.repository;

import com.rinminh.backend_app.transaction.dto.response.*;
import com.rinminh.backend_app.transaction.enums.*;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

@Repository
public class TransactionQueryRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public TransactionQueryRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static final String FROM = " FROM transactions t JOIN wallets w ON w.id=t.wallet_id JOIN categories c ON c.code=t.category_code WHERE w.user_id=:owner AND t.deleted_at IS NULL";
    private static final String SELECT = "SELECT t.*, w.name AS wallet_name, c.label AS category_label";
    private static final RowMapper<TransactionResponse> ROW = (r, n) -> new TransactionResponse(
            Long.toString(r.getLong("id")), Long.toString(r.getLong("wallet_id")), r.getString("wallet_name"),
            TransactionType.valueOf(r.getString("type")), r.getBigDecimal("amount").toPlainString(),
            r.getString("category_code"), r.getString("category_label"), r.getDate("occurred_on").toLocalDate(),
            r.getString("note"), TransactionSource.valueOf(r.getString("source")), r.getLong("version"),
            r.getObject("created_at", java.time.LocalDateTime.class).toInstant(java.time.ZoneOffset.UTC),
            r.getObject("updated_at", java.time.LocalDateTime.class).toInstant(java.time.ZoneOffset.UTC));

    public Optional<TransactionResponse> detail(Long owner, Long id) {
        return jdbc.query(SELECT + FROM + " AND t.id=:id", new MapSqlParameterSource("owner", owner).addValue("id", id), ROW).stream().findFirst();
    }

    public java.util.List<TransactionResponse> recent(Long owner) {
        return jdbc.query(SELECT + FROM + " ORDER BY t.occurred_on DESC,t.id DESC LIMIT 5",
                new MapSqlParameterSource("owner", owner), ROW);
    }

    public TransactionPageResponse list(Long owner, int page, int size, Long walletId, TransactionType type,
            String categoryCode, LocalDate from, LocalDate to, String keyword) {
        var params = new MapSqlParameterSource("owner", owner);
        StringBuilder where = new StringBuilder(FROM);
        if (walletId != null) { where.append(" AND t.wallet_id=:wallet"); params.addValue("wallet", walletId); }
        if (type != null) { where.append(" AND t.type=:type"); params.addValue("type", type.name()); }
        if (categoryCode != null) { where.append(" AND t.category_code=:category"); params.addValue("category", categoryCode); }
        if (from != null) { where.append(" AND t.occurred_on>=:from"); params.addValue("from", from); }
        if (to != null) { where.append(" AND t.occurred_on<=:to"); params.addValue("to", to); }
        if (keyword != null) {
            where.append(" AND t.note COLLATE utf8mb4_0900_ai_ci LIKE CONVERT(:notePattern USING utf8mb4) ESCAPE '!'");
            String literal = keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
            params.addValue("notePattern", "%" + literal + "%");
        }
        long total = jdbc.queryForObject("SELECT COUNT(*)" + where, params, Long.class);
        params.addValue("limit", size).addValue("offset", (long) page * size);
        var items = jdbc.query(SELECT + where + " ORDER BY t.occurred_on DESC, t.id DESC LIMIT :limit OFFSET :offset", params, ROW);
        return new TransactionPageResponse(items, page, size, Long.toString(total), Math.toIntExact((total + size - 1) / size));
    }
}
