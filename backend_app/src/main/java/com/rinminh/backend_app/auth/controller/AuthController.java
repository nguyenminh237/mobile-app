package com.rinminh.backend_app.auth.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.rinminh.backend_app.auth.dto.request.*;
import com.rinminh.backend_app.auth.dto.response.TokenResponse;
import com.rinminh.backend_app.auth.service.AuthService;
import com.rinminh.backend_app.auth.service.AuthSessionService;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.user.dto.response.UserResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService auth;
    private final AuthSessionService sessions;
    public AuthController(AuthService auth, AuthSessionService sessions) { this.auth = auth; this.sessions = sessions; }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request) {
        noQuery(request);
        return auth.register(body, request.getRemoteAddr());
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request) {
        noQuery(request);
        return auth.login(body, request.getRemoteAddr());
    }

    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest body, HttpServletRequest request) {
        noQuery(request);
        return auth.refresh(body, request.getRemoteAddr());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@AuthenticationPrincipal AuthenticatedUser user, @RequestBody(required = false) JsonNode body,
                       HttpServletRequest request) {
        noQuery(request);
        if (body != null) throw ApiException.invalidRequest();
        sessions.logout(user.userId(), user.sessionId());
    }

    private void noQuery(HttpServletRequest request) {
        if (!request.getParameterMap().isEmpty()) throw ApiException.invalidRequest();
    }
}
