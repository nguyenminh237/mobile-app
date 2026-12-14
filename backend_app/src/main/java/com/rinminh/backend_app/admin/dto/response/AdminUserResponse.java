package com.rinminh.backend_app.admin.dto.response;

import com.rinminh.backend_app.user.enums.*;
import com.rinminh.backend_app.user.service.UserAdminSnapshot;
import java.time.Instant;

public record AdminUserResponse(String id, String displayName, String email, UserRole role, UserStatus status,
        String version, Instant createdAt, Instant updatedAt) {
    public static AdminUserResponse of(UserAdminSnapshot u) {
        return new AdminUserResponse(u.id().toString(), u.displayName(), u.email(), u.role(), u.status(),
                Long.toString(u.version()), u.createdAt(), u.updatedAt());
    }
    @Override public String toString() { return "AdminUserResponse[redacted]"; }
}
