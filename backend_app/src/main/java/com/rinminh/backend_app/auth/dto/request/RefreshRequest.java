package com.rinminh.backend_app.auth.dto.request;

import jakarta.validation.constraints.NotBlank;

public record RefreshRequest(@NotBlank String refreshToken) {
    @Override public String toString() { return "RefreshRequest[redacted]"; }
}
