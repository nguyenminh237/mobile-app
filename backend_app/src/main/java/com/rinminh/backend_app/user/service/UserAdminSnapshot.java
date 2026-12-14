package com.rinminh.backend_app.user.service;

import com.rinminh.backend_app.user.entity.User;
import com.rinminh.backend_app.user.enums.UserRole;
import com.rinminh.backend_app.user.enums.UserStatus;
import java.time.Instant;

/** Minimal internal account view; deliberately excludes authentication material. */
public record UserAdminSnapshot(Long id, String displayName, String email, UserRole role, UserStatus status,
        long version, Instant createdAt, Instant updatedAt) {
    static UserAdminSnapshot of(User u) {
        return new UserAdminSnapshot(u.getId(), u.getDisplayName(), u.getEmail(), u.getRole(), u.getStatus(),
                u.getVersion(), u.getCreatedAt(), u.getUpdatedAt());
    }
    @Override public String toString() { return "UserAdminSnapshot[redacted]"; }
}
