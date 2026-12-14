package com.rinminh.backend_app.admin.dto.request;

import com.rinminh.backend_app.user.enums.UserStatus;

public record AdminUserQuery(int page, int size, String q, UserStatus status) { }
