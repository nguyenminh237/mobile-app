package com.rinminh.backend_app.report.controller;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.util.RequestValues;
import com.rinminh.backend_app.report.dto.response.*;
import com.rinminh.backend_app.report.service.ReportService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.YearMonth;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ReportController {
    private final ReportService reports;
    public ReportController(ReportService reports) { this.reports = reports; }

    @GetMapping("/overview")
    public OverviewResponse overview(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request) {
        RequestValues.query(request, "month");
        return reports.overview(user.userId(), month(request.getParameter("month")));
    }
    @GetMapping("/reports/monthly")
    public MonthlyReportResponse monthly(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request) {
        RequestValues.query(request, "month", "walletId");
        var month = month(request.getParameter("month"));
        Long wallet = request.getParameter("walletId") == null ? null : RequestValues.id(request.getParameter("walletId"));
        return reports.monthly(user.userId(), month, wallet);
    }
    private static YearMonth month(String raw) {
        if (raw == null) throw ApiException.invalidRequest();
        if (!raw.matches("[0-9]{4}-(0[1-9]|1[0-2])") || raw.startsWith("0000")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_FORMAT", "Month must be a valid YYYY-MM calendar month.");
        }
        return YearMonth.parse(raw);
    }
}
