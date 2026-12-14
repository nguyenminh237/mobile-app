package com.rinminh.backend_app.auth.service;

import com.rinminh.backend_app.auth.entity.AuthSession;
import com.rinminh.backend_app.auth.entity.RefreshToken;
import com.rinminh.backend_app.auth.repository.AuthSessionRepository;
import com.rinminh.backend_app.auth.repository.RefreshTokenRepository;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.user.enums.UserRole;
import com.rinminh.backend_app.user.service.UserAccessService;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class AuthSessionAccessTest {
    AuthSessionRepository sessions=mock(AuthSessionRepository.class);
    RefreshTokenRepository refresh=mock(RefreshTokenRepository.class);
    UserAccessService users=mock(UserAccessService.class);
    TokenService tokens=mock(TokenService.class);
    AuthRateLimiter limiter=mock(AuthRateLimiter.class);
    Instant now=Instant.parse("2026-12-11T00:00:00Z");
    AuthSessionService service;
    @BeforeEach void setup() {
        var props=new AuthProperties("", "issuer","audience",900,604800,30,4,5,30,5,1000);
        service=new AuthSessionService(sessions,refresh,tokens,Clock.fixed(now,ZoneOffset.UTC),props,limiter,users);
    }
    @Test void loginLocksUserBeforeCreatingSession() {
        when(sessions.save(any())).thenAnswer(i -> i.getArgument(0));
        service.login(1L);
        var order=inOrder(users,sessions); order.verify(users).lockActive(1L); order.verify(sessions).save(any());
    }
    @Test void lockedUserCannotLoginOrCreateToken() {
        doThrow(ApiException.unauthorized("INVALID_CREDENTIALS")).when(users).lockActive(1L);
        assertThatThrownBy(() -> service.login(1L)).isInstanceOf(ApiException.class);
        verifyNoInteractions(sessions,refresh,tokens);
    }
    @Test void activeSessionReturnsCurrentDbRole() {
        when(sessions.findById("sid")).thenReturn(Optional.of(new AuthSession("sid",1L,now.plusSeconds(100),now)));
        when(users.requireActive(1L)).thenReturn(UserRole.ADMIN);
        assertThat(service.requireActive(1L,"sid")).isEqualTo(UserRole.ADMIN);
    }
    @Test void lockedAccountIsRejectedEvenWithValidSession() {
        when(sessions.findById("sid")).thenReturn(Optional.of(new AuthSession("sid",1L,now.plusSeconds(100),now)));
        when(users.requireActive(1L)).thenThrow(ApiException.unauthorized("INVALID_CREDENTIALS"));
        assertThatThrownBy(() -> service.requireActive(1L,"sid")).isInstanceOf(ApiException.class);
    }
    private void pointer() {
        var ptr=mock(RefreshTokenRepository.Pointer.class);
        when(ptr.getId()).thenReturn(3L); when(ptr.getSessionId()).thenReturn("sid"); when(ptr.getUserId()).thenReturn(1L);
        when(refresh.pointer("hash")).thenReturn(Optional.of(ptr));
    }
    @Test void refreshLocksUserThenSessionThenTokenAndKeepsReuseRevocationOutcome() {
        pointer();
        var session=new AuthSession("sid",1L,now.plusSeconds(100),now);
        var consumed=new RefreshToken("sid","hash",now.plusSeconds(100)); consumed.consume(now.minusSeconds(1));
        when(sessions.lockById("sid")).thenReturn(Optional.of(session));
        when(refresh.lockById(3L)).thenReturn(Optional.of(consumed));
        assertThat(service.refresh("hash","ip").error()).isEqualTo("REFRESH_REUSE_DETECTED");
        assertThat(session.getRevokedAt()).isEqualTo(now);
        var order=inOrder(users,sessions,refresh);
        order.verify(refresh).pointer("hash"); order.verify(users).lockActive(1L);
        order.verify(sessions).lockById("sid"); order.verify(refresh).lockById(3L);
    }
    @Test void blockedRefreshDoesNotLockOrRotateTokens() {
        pointer(); doThrow(ApiException.unauthorized("INVALID_CREDENTIALS")).when(users).lockActive(1L);
        assertThatThrownBy(() -> service.refresh("hash","ip")).isInstanceOf(ApiException.class);
        verify(sessions,never()).lockById(any()); verify(refresh,never()).lockById(any()); verifyNoInteractions(tokens);
    }
    @Test void revokeAllIsIdempotentAndDoesNotRestoreRevokedSessions() {
        var old=new AuthSession("old",1L,now.plusSeconds(100),now); old.revoke(now.minusSeconds(1));
        var current=new AuthSession("new",1L,now.plusSeconds(100),now);
        when(sessions.lockAllByUserId(1L)).thenReturn(List.of(old,current));
        service.revokeAllForUser(1L); service.revokeAllForUser(1L);
        assertThat(old.getRevokedAt()).isEqualTo(now.minusSeconds(1)); assertThat(current.getRevokedAt()).isEqualTo(now);
    }
}
