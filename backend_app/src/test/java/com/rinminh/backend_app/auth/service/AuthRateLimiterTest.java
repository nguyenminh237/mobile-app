package com.rinminh.backend_app.auth.service;

import com.rinminh.backend_app.auth.MutableClock;
import com.rinminh.backend_app.common.exception.ApiException;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class AuthRateLimiterTest {
    private final MutableClock clock = new MutableClock();
    private final AuthProperties properties = new AuthProperties("unused-test-key", "issuer", "audience", 900, 604800, 30, 12, 5, 30, 5, 100);
    private final AuthRateLimiter limiter = new AuthRateLimiter(clock, properties);

    @Test
    void fiveFailedLoginsAreScopedToIpAndEmailAndExpireUsingClock() {
        for (int i = 0; i < 5; i++) limiter.loginAttempt("ip1", "a@example.test");
        assertThatThrownBy(() -> limiter.loginAttempt("ip1", "a@example.test")).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo("RATE_LIMITED");
            assertThat(e.retryAfter()).isEqualTo(60L);
        });
        assertThatCode(() -> limiter.loginAttempt("ip2", "a@example.test")).doesNotThrowAnyException();
        assertThatCode(() -> limiter.loginAttempt("ip1", "b@example.test")).doesNotThrowAnyException();
        clock.advance(Duration.ofSeconds(59));
        assertThatThrownBy(() -> limiter.loginAttempt("ip1", "a@example.test")).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.retryAfter()).isEqualTo(1L));
        clock.advance(Duration.ofSeconds(1));
        assertThatCode(() -> limiter.loginAttempt("ip1", "a@example.test")).doesNotThrowAnyException();
    }

    @Test
    void successfulLoginResetsFailureCounter() {
        String key = "";
        for (int i = 0; i < 5; i++) key = limiter.loginAttempt("ip1", "a@example.test");
        limiter.loginSucceeded(key);
        assertThatCode(() -> limiter.loginAttempt("ip1", "a@example.test")).doesNotThrowAnyException();
    }

    @Test
    void refreshHasThirtyRequestsPerSessionAndIndependentWindows() {
        for (int i = 0; i < 30; i++) limiter.refresh("session-a");
        assertThatThrownBy(() -> limiter.refresh("session-a")).isInstanceOf(ApiException.class);
        assertThatCode(() -> limiter.refresh("session-b")).doesNotThrowAnyException();
        clock.advance(Duration.ofMinutes(1));
        assertThatCode(() -> limiter.refresh("session-a")).doesNotThrowAnyException();
    }

    @Test
    void boundedStorageFailsClosedAndReleasesExpiredKeys() {
        for (int i = 0; i < 100; i++) limiter.registration("ip" + i);
        assertThatThrownBy(() -> limiter.registration("new-ip")).isInstanceOf(ApiException.class);
        clock.advance(Duration.ofMinutes(1));
        assertThatCode(() -> limiter.registration("new-ip")).doesNotThrowAnyException();
    }

    @Test
    void successfulLoginClearsEarlierFailures() {
        String key = null;
        for (int i = 0; i < 5; i++) key = limiter.loginAttempt("ip", "user@example.test");
        limiter.loginSucceeded(key);
        for (int i = 0; i < 5; i++) limiter.loginAttempt("ip", "user@example.test");
        assertThatThrownBy(() -> limiter.loginAttempt("ip", "user@example.test")).isInstanceOf(ApiException.class);
    }
}
