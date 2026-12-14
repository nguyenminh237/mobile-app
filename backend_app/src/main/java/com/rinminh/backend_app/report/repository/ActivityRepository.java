package com.rinminh.backend_app.report.repository;

import com.rinminh.backend_app.common.util.LedgerQuery;
import com.rinminh.backend_app.report.dto.response.*;
import com.rinminh.backend_app.report.enums.ActivityKind;
import com.rinminh.backend_app.transaction.dto.response.TransactionResponse;
import com.rinminh.backend_app.transaction.enums.*;
import com.rinminh.backend_app.transfer.dto.response.TransferResponse;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

/** Read model only: one row per live transaction or transfer, never one row per transfer endpoint. */
@Repository
public class ActivityRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public ActivityRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static final String TRANSACTIONS = """
            SELECT t.id AS record_id, t.occurred_on, t.created_at, t.type AS kind,
                t.amount, t.note, t.wallet_id, w.name AS wallet_name, t.category_code,
                c.label AS category_label, t.source, t.version, t.updated_at,
                NULL AS source_wallet_id, NULL AS destination_wallet_id
            FROM transactions t JOIN wallets w ON w.id=t.wallet_id JOIN categories c ON c.code=t.category_code
            WHERE w.user_id=:owner AND t.deleted_at IS NULL
            """;
    private static final String TRANSFERS = """
            SELECT t.id AS record_id, t.occurred_on, t.created_at, 'TRANSFER' AS kind,
                t.amount, t.note, NULL AS wallet_id, NULL AS wallet_name, NULL AS category_code,
                NULL AS category_label, NULL AS source, NULL AS version, NULL AS updated_at,
                t.source_wallet_id, t.destination_wallet_id
            FROM transfers t JOIN wallets s ON s.id=t.source_wallet_id JOIN wallets d ON d.id=t.destination_wallet_id
            WHERE s.user_id=:owner AND d.user_id=:owner
            """;

    public ActivityPageResponse list(Long owner, LedgerQuery query, ActivityKind kind) {
        var params = new MapSqlParameterSource("owner", owner);
        List<String> branches = new ArrayList<>();
        if (kind != ActivityKind.TRANSFER) {
            String sql = TRANSACTIONS + dates(query, params);
            if (query.walletId() != null) { sql += " AND t.wallet_id=:wallet"; params.addValue("wallet", query.walletId()); }
            if (kind != null) { sql += " AND t.type=:kind"; params.addValue("kind", kind.name()); }
            branches.add(sql);
        }
        if (kind == null || kind == ActivityKind.TRANSFER) {
            String sql = TRANSFERS + dates(query, params);
            if (query.walletId() != null) {
                sql += " AND (t.source_wallet_id=:wallet OR t.destination_wallet_id=:wallet)";
                params.addValue("wallet", query.walletId());
            }
            branches.add(sql);
        }
        String union = "(" + String.join(" UNION ALL ", branches) + ") activity";
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM " + union, params, Long.class);
        params.addValue("limit", query.size()).addValue("offset", (long) query.page() * query.size());
        var items = jdbc.query("SELECT * FROM " + union
                        + " ORDER BY occurred_on DESC, created_at DESC, kind ASC, record_id DESC LIMIT :limit OFFSET :offset",
                params, (r, n) -> map(r));
        return new ActivityPageResponse(items, query.page(), query.size(), Long.toString(total),
                Math.toIntExact((total + query.size() - 1) / query.size()));
    }

    private String dates(LedgerQuery query, MapSqlParameterSource params) {
        String sql = "";
        if (query.from() != null) { sql += " AND t.occurred_on>=:from"; params.addValue("from", query.from()); }
        if (query.to() != null) { sql += " AND t.occurred_on<=:to"; params.addValue("to", query.to()); }
        return sql;
    }

    private ActivityResponse map(ResultSet r) throws SQLException {
        var kind = ActivityKind.valueOf(r.getString("kind"));
        String id = Long.toString(r.getLong("record_id"));
        String amount = r.getBigDecimal("amount").toPlainString();
        var date = r.getDate("occurred_on").toLocalDate();
        String note = r.getString("note");
        Instant created = r.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC);
        if (kind == ActivityKind.TRANSFER) {
            return new TransferActivityResponse(new TransferResponse(id, Long.toString(r.getLong("source_wallet_id")),
                    Long.toString(r.getLong("destination_wallet_id")), amount, date, note, created));
        }
        return new TransactionActivityResponse(kind, new TransactionResponse(id, Long.toString(r.getLong("wallet_id")),
                r.getString("wallet_name"), TransactionType.valueOf(kind.name()), amount, r.getString("category_code"),
                r.getString("category_label"), date, note, TransactionSource.valueOf(r.getString("source")),
                r.getLong("version"), created, r.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)));
    }
}
