package com.rinminh.backend_app.auth.service;

import com.rinminh.backend_app.auth.dto.response.TokenResponse;
import com.rinminh.backend_app.auth.entity.AuthSession;
import com.rinminh.backend_app.auth.entity.RefreshToken;
import com.rinminh.backend_app.auth.repository.AuthSessionRepository;
import com.rinminh.backend_app.auth.repository.RefreshTokenRepository;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.user.service.UserAccessService;
import com.rinminh.backend_app.user.enums.UserRole;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthSessionService {
    private final AuthSessionRepository sessions;
    private final RefreshTokenRepository refreshTokens;
    private final TokenService tokens;
    private final Clock clock;
    private final AuthProperties properties;
    private final AuthRateLimiter limiter;
    private final UserAccessService users;

    public AuthSessionService(AuthSessionRepository sessions, RefreshTokenRepository refreshTokens,
            TokenService tokens, Clock clock, AuthProperties properties, AuthRateLimiter limiter, UserAccessService users) {
        this.sessions = sessions; this.refreshTokens = refreshTokens; this.tokens = tokens;
        this.clock = clock; this.properties = properties; this.limiter = limiter;
        this.users = users;
    }

    public record RefreshOutcome(TokenResponse tokens, String error) {
        @Override public String toString() { return "RefreshOutcome[redacted]"; }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TokenResponse login(Long userId) {
        users.lockActive(userId);
        // Match DATETIME(6) before returning the first deadline so refresh preserves it exactly.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        AuthSession session = sessions.save(new AuthSession(UUID.randomUUID().toString(), userId,
                now.plusSeconds(properties.sessionTtlSeconds()), now));
        return issue(session);
    }

    @Transactional(readOnly = true)
    public UserRole requireActive(Long userId, String sessionId) {
        AuthSession session = sessions.findById(sessionId).orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN"));
        String error = sessionError(session, userId);
        if (error != null) throw ApiException.unauthorized(error);
        return users.requireActive(userId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RefreshOutcome refresh(String hash, String ip) {
        var pointer = refreshTokens.pointer(hash);
        if (pointer.isEmpty()) {
            limiter.unknownRefresh(ip);
            return new RefreshOutcome(null, "INVALID_TOKEN");
        }
        limiter.refresh(pointer.get().getSessionId());
        // User -> session -> token, consistent with bootstrap and future account locking.
        users.lockActive(pointer.get().getUserId());
        AuthSession session = sessions.lockById(pointer.get().getSessionId()).orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN"));
        String error = sessionError(session, session.getUserId());
        if (error != null) return new RefreshOutcome(null, error);
        RefreshToken token = refreshTokens.lockById(pointer.get().getId()).orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN"));
        Instant now = clock.instant();
        if (token.getConsumedAt() != null) {
            session.revoke(now);
            // Return a value so the transaction COMMITs revocation before the caller throws 401.
            return new RefreshOutcome(null, "REFRESH_REUSE_DETECTED");
        }
        if (!now.isBefore(token.getExpiresAt())) return new RefreshOutcome(null, "SESSION_EXPIRED");
        token.consume(now);
        session.markUsed(now);
        return new RefreshOutcome(issue(session), null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void logout(Long userId, String sessionId) {
        users.lockActive(userId);
        AuthSession session = sessions.lockById(sessionId).orElseThrow(() -> ApiException.unauthorized("INVALID_TOKEN"));
        String error = sessionError(session, userId);
        if (error != null) throw ApiException.unauthorized(error);
        session.revoke(clock.instant());
    }

    /** Caller must hold the user's row lock in the same transaction. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void revokeAllForUser(Long userId) {
        Instant now = clock.instant();
        sessions.lockAllByUserId(userId).forEach(session -> session.revoke(now));
    }

    private String sessionError(AuthSession session, Long userId) {
        if (!session.getUserId().equals(userId)) return "INVALID_TOKEN";
        if (session.getRevokedAt() != null) return "SESSION_REVOKED";
        if (!clock.instant().isBefore(session.getExpiresAt())) return "SESSION_EXPIRED";
        return null;
    }

    private TokenResponse issue(AuthSession session) {
        String raw = TokenSecrets.newRefreshToken();
        refreshTokens.save(new RefreshToken(session.getId(), TokenSecrets.hash(raw), session.getExpiresAt()));
        return tokens.issue(session.getUserId(), session.getId(), session.getExpiresAt(), raw);
    }
}
