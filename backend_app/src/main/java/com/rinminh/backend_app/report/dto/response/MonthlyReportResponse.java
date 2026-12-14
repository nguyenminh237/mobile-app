package com.rinminh.backend_app.report.dto.response;

import java.util.List;

public record MonthlyReportResponse(String month, String walletId, String income, String expense,
        String net, List<ExpenseCategoryTotalResponse> expenseByCategory) { }
