package com.rinminh.backend_app.common.security;

public record AuthenticatedUser(Long userId, String sessionId) { }
