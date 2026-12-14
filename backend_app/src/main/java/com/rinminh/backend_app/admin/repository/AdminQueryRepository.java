package com.rinminh.backend_app.admin.repository;

import com.rinminh.backend_app.admin.dto.request.*;
import com.rinminh.backend_app.admin.dto.response.*;
import com.rinminh.backend_app.admin.enums.AdminAuditAction;
import com.rinminh.backend_app.user.enums.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

/** Explicit minimal projections; reads users/audit only, never credentials or financial tables. */
@Repository
public class AdminQueryRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public AdminQueryRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }
    private static final String USER_COLUMNS = "id,display_name,email,role,status,version,created_at,updated_at";
    private static final RowMapper<AdminUserResponse> USER = (r,n) -> new AdminUserResponse(r.getString("id"),
            r.getString("display_name"),r.getString("email"),UserRole.valueOf(r.getString("role")),
            UserStatus.valueOf(r.getString("status")),r.getString("version"),instant(r,"created_at"),instant(r,"updated_at"));
    private static Instant instant(ResultSet r, String column) throws SQLException {
        return r.getObject(column, LocalDateTime.class).toInstant(ZoneOffset.UTC);
    }
    private static LocalDateTime sqlTime(Instant value) { return LocalDateTime.ofInstant(value, ZoneOffset.UTC); }
    public Optional<AdminUserResponse> user(Long id) {
        return jdbc.query("SELECT " + USER_COLUMNS + " FROM users WHERE id=:id",new MapSqlParameterSource("id",id),USER).stream().findFirst();
    }
    public AdminDashboardResponse dashboard(Instant start, Instant asOf) {
        String sql = "SELECT COUNT(*) AS total,COALESCE(SUM(status='ACTIVE'),0) AS active,"
                + "COALESCE(SUM(status='LOCKED'),0) AS locked,"
                + "COALESCE(SUM(created_at>=:start AND created_at<=:asOf),0) AS recent FROM users WHERE role='USER'";
        return jdbc.queryForObject(sql,new MapSqlParameterSource("start",sqlTime(start)).addValue("asOf",sqlTime(asOf)),
                (r,n)->new AdminDashboardResponse(r.getString("total"),r.getString("active"),r.getString("locked"),r.getString("recent"),asOf));
    }
    public AdminPageResponse<AdminUserResponse> users(AdminUserQuery query) {
        var params = new MapSqlParameterSource();
        var where = new StringBuilder(" FROM users WHERE role='USER'");
        if(query.status()!=null) { where.append(" AND status=:status"); params.addValue("status",query.status().name()); }
        if(query.q()!=null) {
            where.append(" AND (email LIKE :q ESCAPE '!' OR display_name LIKE :q ESCAPE '!')");
            params.addValue("q","%"+query.q().replace("!","!!").replace("%","!%").replace("_","!_")+"%");
        }
        long total = jdbc.queryForObject("SELECT COUNT(*)"+where,params,Long.class);
        params.addValue("limit",query.size()).addValue("offset",(long)query.page()*query.size());
        var items = jdbc.query("SELECT "+USER_COLUMNS+where+" ORDER BY created_at DESC,id DESC LIMIT :limit OFFSET :offset",params,USER);
        return new AdminPageResponse<>(items,query.page(),query.size(),Long.toString(total),Math.toIntExact((total+query.size()-1)/query.size()));
    }
    public AdminPageResponse<AdminAuditResponse> audit(AdminAuditQuery query) {
        var params = new MapSqlParameterSource();
        var where = new StringBuilder(" FROM admin_audit_logs WHERE 1=1");
        if(query.actorId()!=null) { where.append(" AND actor_user_id=:actor"); params.addValue("actor",query.actorId()); }
        if(query.targetUserId()!=null) { where.append(" AND target_user_id=:target"); params.addValue("target",query.targetUserId()); }
        if(query.action()!=null) { where.append(" AND action=:action"); params.addValue("action",query.action().name()); }
        if(query.from()!=null) { where.append(" AND created_at>=:from"); params.addValue("from",sqlTime(query.from())); }
        if(query.to()!=null) { where.append(" AND created_at<:to"); params.addValue("to",sqlTime(query.to())); }
        long total = jdbc.queryForObject("SELECT COUNT(*)"+where,params,Long.class);
        params.addValue("limit",query.size()).addValue("offset",(long)query.page()*query.size());
        var items = jdbc.query("SELECT id,actor_user_id,target_user_id,action,reason,previous_status,new_status,trace_id,created_at"
                +where+" ORDER BY created_at DESC,id DESC LIMIT :limit OFFSET :offset",params,
                (r,n)->new AdminAuditResponse(r.getString("id"),r.getString("actor_user_id"),r.getString("target_user_id"),
                        AdminAuditAction.valueOf(r.getString("action")),r.getString("reason"),status(r.getString("previous_status")),
                        status(r.getString("new_status")),r.getString("trace_id"),instant(r,"created_at")));
        return new AdminPageResponse<>(items,query.page(),query.size(),Long.toString(total),Math.toIntExact((total+query.size()-1)/query.size()));
    }
    private static UserStatus status(String value) { return value==null?null:UserStatus.valueOf(value); }
}
