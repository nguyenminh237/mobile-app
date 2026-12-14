package com.rinminh.backend_app.user.service;

/** Internal authentication data, never an HTTP response DTO. */
public record UserCredentials(Long id, String passwordHash) {
    @Override public String toString() { return "UserCredentials[redacted]"; }
}
