package com.rinminh.backend_app.user.controller;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.user.dto.response.UserResponse;
import com.rinminh.backend_app.user.service.UserProfileService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserController {
    private final UserProfileService users;
    public UserController(UserProfileService users) { this.users = users; }

    @GetMapping("/api/v1/me")
    public UserResponse me(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request) {
        if (!request.getParameterMap().isEmpty()) throw ApiException.invalidRequest();
        return users.me(user.userId());
    }
}
