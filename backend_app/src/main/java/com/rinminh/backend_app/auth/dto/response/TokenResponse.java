package com.rinminh.backend_app.auth.dto.response;

import java.time.Instant;

public record TokenResponse(String accessToken, String refreshToken, String tokenType,
                            long expiresIn, Instant sessionExpiresAt) {
    @Override public String toString() { return "TokenResponse[redacted]"; }
}
