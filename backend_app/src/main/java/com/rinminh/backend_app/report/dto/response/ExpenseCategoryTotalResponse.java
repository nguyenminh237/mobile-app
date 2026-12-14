package com.rinminh.backend_app.report.dto.response;

import java.math.BigDecimal;

public record ExpenseCategoryTotalResponse(String categoryCode, String label, String amount, BigDecimal percentage) { }
