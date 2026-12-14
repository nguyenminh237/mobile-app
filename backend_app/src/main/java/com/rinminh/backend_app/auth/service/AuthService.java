package com.rinminh.backend_app.auth.service;

import com.rinminh.backend_app.auth.dto.request.*;
import com.rinminh.backend_app.auth.dto.response.TokenResponse;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.user.dto.response.UserResponse;
import com.rinminh.backend_app.user.service.UserService;
import java.nio.charset.StandardCharsets;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** Nontransactional HTTP-use-case facade; transaction boundaries are in owning services. */
@Service
public class AuthService {
    private final UserService users;
    private final AuthSessionService sessions;
    private final PasswordEncoder passwords;
    private final AuthRateLimiter limiter;
    private final String dummyHash;

    public AuthService(UserService users, AuthSessionService sessions, PasswordEncoder passwords, AuthRateLimiter limiter) {
        this.users = users; this.sessions = sessions; this.passwords = passwords; this.limiter = limiter;
        this.dummyHash = passwords.encode("dummy-password-for-timing-only");
    }

    public UserResponse register(RegisterRequest request, String ip) {
        limiter.registration(ip);
        try {
            return users.create(request.displayName(), request.email(), passwords.encode(request.password()));
        } catch (DataIntegrityViolationException exception) {
            // UserService transaction has already rolled back, including concurrent duplicate registration.
            if (users.credentials(request.email()).isPresent()) {
                throw new ApiException(HttpStatus.CONFLICT, "EMAIL_ALREADY_EXISTS", "Email is already registered.");
            }
            throw exception;
        }
    }

    public TokenResponse login(LoginRequest request, String ip) {
        String rateKey = limiter.loginAttempt(ip, request.email());
        var credentials = users.credentials(request.email());
        boolean oversized = request.password().getBytes(StandardCharsets.UTF_8).length > 72;
        boolean matches = passwords.matches(oversized ? "invalid-long-password" : request.password(),
                credentials.map(value -> value.passwordHash()).orElse(dummyHash));
        if (oversized || !matches || credentials.isEmpty()) throw ApiException.unauthorized("INVALID_CREDENTIALS");
        limiter.loginSucceeded(rateKey);
        return sessions.login(credentials.get().id());
    }

    public TokenResponse refresh(RefreshRequest request, String ip) {
        var result = sessions.refresh(TokenSecrets.hash(request.refreshToken()), ip);
        // Invoked after the proxy commits. Never move this throw inside refresh's transaction.
        if (result.error() != null) throw ApiException.unauthorized(result.error());
        return result.tokens();
    }
}
