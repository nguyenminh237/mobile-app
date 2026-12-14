package com.rinminh.backend_app.common.util;

import com.rinminh.backend_app.common.exception.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.*;

/** HTTP pagination/date/wallet parsing shared by transfer and activity reads. */
public record LedgerQuery(int page, int size, LocalDate from, LocalDate to, Long walletId) {
    public static LedgerQuery parse(HttpServletRequest request, String... extraParameters) {
        var allowed = new ArrayList<>(List.of("page", "size", "from", "to", "walletId"));
        allowed.addAll(Arrays.asList(extraParameters));
        RequestValues.query(request, allowed.toArray(String[]::new));
        long page = request.getParameter("page") == null ? 0 : RequestValues.nonNegative(request.getParameter("page"));
        long size = request.getParameter("size") == null ? 20 : RequestValues.nonNegative(request.getParameter("size"));
        if (page > Integer.MAX_VALUE || size < 1 || size > 100) throw ApiException.invalidRequest();
        LocalDate from = request.getParameter("from") == null ? null : DateValues.date(request.getParameter("from"));
        LocalDate to = request.getParameter("to") == null ? null : DateValues.date(request.getParameter("to"));
        if (from != null && to != null && from.isAfter(to)) throw ApiException.invalidRequest();
        Long wallet = request.getParameter("walletId") == null ? null : RequestValues.id(request.getParameter("walletId"));
        return new LedgerQuery((int) page, (int) size, from, to, wallet);
    }
}
