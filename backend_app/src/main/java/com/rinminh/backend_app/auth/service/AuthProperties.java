package com.rinminh.backend_app.auth.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.auth")
public record AuthProperties(String jwtSecretBase64, String issuer, String audience,
        long accessTokenTtlSeconds, long sessionTtlSeconds, long clockSkewSeconds,
        int bcryptCost, int loginFailuresPerMinute, int refreshRequestsPerMinute,
        int registerRequestsPerMinute, int rateLimitMaxKeys) {
    public AuthProperties {
        if (issuer == null || issuer.isBlank() || audience == null || audience.isBlank()
                || accessTokenTtlSeconds < 1 || sessionTtlSeconds < accessTokenTtlSeconds
                || clockSkewSeconds < 0 || bcryptCost < 4 || bcryptCost > 31
                || loginFailuresPerMinute < 1 || refreshRequestsPerMinute < 1
                || registerRequestsPerMinute < 1 || rateLimitMaxKeys < 1) {
            throw new IllegalArgumentException("Invalid authentication configuration.");
        }
    }
    @Override public String toString() { return "AuthProperties[redacted]"; }
}
