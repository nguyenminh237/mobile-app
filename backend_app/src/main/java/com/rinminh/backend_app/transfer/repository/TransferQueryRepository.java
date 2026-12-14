package com.rinminh.backend_app.transfer.repository;

import com.rinminh.backend_app.common.util.LedgerQuery;
import com.rinminh.backend_app.transfer.dto.response.*;
import java.time.*;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

@Repository
public class TransferQueryRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public TransferQueryRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    public TransferPageResponse list(Long owner, LedgerQuery query) {
        var params = new MapSqlParameterSource("owner", owner);
        StringBuilder where = new StringBuilder(" FROM transfers t JOIN wallets s ON s.id=t.source_wallet_id JOIN wallets d ON d.id=t.destination_wallet_id WHERE s.user_id=:owner AND d.user_id=:owner");
        if (query.walletId() != null) {
            where.append(" AND (t.source_wallet_id=:wallet OR t.destination_wallet_id=:wallet)");
            params.addValue("wallet", query.walletId());
        }
        if (query.from() != null) { where.append(" AND t.occurred_on>=:from"); params.addValue("from", query.from()); }
        if (query.to() != null) { where.append(" AND t.occurred_on<=:to"); params.addValue("to", query.to()); }
        long total = jdbc.queryForObject("SELECT COUNT(*)" + where, params, Long.class);
        params.addValue("limit", query.size()).addValue("offset", (long) query.page() * query.size());
        var items = jdbc.query("SELECT t.*" + where + " ORDER BY t.occurred_on DESC, t.id DESC LIMIT :limit OFFSET :offset", params,
                (r, n) -> new TransferResponse(Long.toString(r.getLong("id")), Long.toString(r.getLong("source_wallet_id")),
                        Long.toString(r.getLong("destination_wallet_id")), r.getBigDecimal("amount").toPlainString(),
                        r.getDate("occurred_on").toLocalDate(), r.getString("note"),
                        r.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)));
        return new TransferPageResponse(items, query.page(), query.size(), Long.toString(total),
                Math.toIntExact((total + query.size() - 1) / query.size()));
    }
}
