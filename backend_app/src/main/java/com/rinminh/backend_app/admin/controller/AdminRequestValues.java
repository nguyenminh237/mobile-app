package com.rinminh.backend_app.admin.controller;

import com.rinminh.backend_app.admin.dto.request.*;
import com.rinminh.backend_app.admin.enums.AdminAuditAction;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.util.RequestValues;
import com.rinminh.backend_app.user.enums.UserStatus;
import jakarta.servlet.http.HttpServletRequest;
import java.time.*;

final class AdminRequestValues {
    private AdminRequestValues() { }
    static void noBody(HttpServletRequest r) {
        if (r.getContentLengthLong() > 0 || r.getHeader("Transfer-Encoding") != null) throw ApiException.invalidRequest();
    }
    private static int page(HttpServletRequest r) {
        long value = r.getParameter("page") == null ? 0 : RequestValues.nonNegative(r.getParameter("page"));
        if (value > Integer.MAX_VALUE) throw ApiException.invalidRequest();
        return (int) value;
    }
    private static int size(HttpServletRequest r) {
        long value = r.getParameter("size") == null ? 20 : RequestValues.nonNegative(r.getParameter("size"));
        if (value < 1 || value > 100) throw ApiException.invalidRequest();
        return (int) value;
    }
    static AdminUserQuery users(HttpServletRequest r) {
        noBody(r); RequestValues.query(r, "page", "size", "q", "status");
        String q = r.getParameter("q");
        if (q != null) {
            q = q.strip();
            if (q.isEmpty() || q.codePointCount(0, q.length()) > 100) throw ApiException.invalidRequest();
        }
        return new AdminUserQuery(page(r), size(r), q, enumeration(r.getParameter("status"), UserStatus.class));
    }
    static AdminAuditQuery audit(HttpServletRequest r) {
        noBody(r); RequestValues.query(r, "page", "size", "actorId", "targetUserId", "action", "from", "to");
        Instant from = timestamp(r.getParameter("from")), to = timestamp(r.getParameter("to"));
        if (from != null && to != null && !from.isBefore(to)) throw ApiException.invalidRequest();
        return new AdminAuditQuery(page(r), size(r), id(r.getParameter("actorId")), id(r.getParameter("targetUserId")),
                enumeration(r.getParameter("action"), AdminAuditAction.class), from, to);
    }
    private static Long id(String value) { return value == null ? null : RequestValues.id(value); }
    private static <T extends Enum<T>> T enumeration(String value, Class<T> type) {
        if (value == null) return null;
        try { return Enum.valueOf(type, value); }
        catch (IllegalArgumentException ex) { throw ApiException.invalidRequest(); }
    }
    private static Instant timestamp(String value) {
        if (value == null) return null;
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]{1,6})?Z")) throw ApiException.invalidRequest();
        try {
            Instant result = OffsetDateTime.parse(value).toInstant();
            if (result.atOffset(ZoneOffset.UTC).getYear() < 1000 || result.atOffset(ZoneOffset.UTC).getYear() > 9999) throw ApiException.invalidRequest();
            return result;
        } catch (DateTimeException ex) { throw ApiException.invalidRequest(); }
    }
}
