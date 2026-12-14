package com.rinminh.backend_app.auth.service;

import com.rinminh.backend_app.common.exception.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Single-process fixed windows; remoteAddr is used, never client-supplied forwarded headers. */
@Component
public class AuthRateLimiter {
    private final Clock clock;
    private final AuthProperties properties;
    private final Map<String, Window> windows = new HashMap<>();
    private record Window(Instant until, int count) { }
    public AuthRateLimiter(Clock clock, AuthProperties properties) { this.clock = clock; this.properties = properties; }

    public String loginAttempt(String ip, String email) {
        String key = "login:" + TokenSecrets.hash(ip + "\n" + email);
        take(key, properties.loginFailuresPerMinute());
        return key;
    }

    public synchronized void loginSucceeded(String key) { windows.remove(key); }
    public void registration(String ip) { take("register:" + TokenSecrets.hash(ip), properties.registerRequestsPerMinute()); }
    public void refresh(String sessionId) { take("refresh:" + sessionId, properties.refreshRequestsPerMinute()); }
    public void unknownRefresh(String ip) { take("unknown-refresh:" + TokenSecrets.hash(ip), properties.refreshRequestsPerMinute()); }

    private synchronized void take(String key, int limit) {
        Instant now = clock.instant();
        windows.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().until()));
        Window current = windows.get(key);
        if (current == null && windows.size() >= properties.rateLimitMaxKeys()) throw limited(60);
        if (current == null) current = new Window(now.plusSeconds(60), 0);
        if (current.count() >= limit) {
            long millis = java.time.Duration.between(now, current.until()).toMillis();
            throw limited(Math.max(1, (millis + 999) / 1000));
        }
        // Reserve before BCrypt to bound concurrent work. A successful login resets its bucket.
        windows.put(key, new Window(current.until(), current.count() + 1));
    }

    private ApiException limited(long seconds) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many requests. Try again later.", seconds);
    }
}
