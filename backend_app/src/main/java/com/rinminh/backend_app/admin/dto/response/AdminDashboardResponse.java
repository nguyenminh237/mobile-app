package com.rinminh.backend_app.admin.dto.response;

import java.time.Instant;

public record AdminDashboardResponse(String totalUsers, String activeUsers, String lockedUsers,
        String newUsersLast7Days, Instant asOf) { }
