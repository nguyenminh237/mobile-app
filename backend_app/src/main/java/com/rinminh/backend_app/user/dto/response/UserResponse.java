package com.rinminh.backend_app.user.dto.response;

public record UserResponse(String id, String displayName, String email, boolean walletSetupRequired) {
    @Override public String toString() { return "UserResponse[redacted]"; }
}
