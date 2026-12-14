package com.rinminh.backend_app.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rinminh.backend_app.common.exception.ApiErrors;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

@Component
public class SecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {
    private final ObjectMapper json;
    public SecurityErrorHandler(ObjectMapper json) { this.json = json; }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException exception) throws IOException {
        String code = "INVALID_TOKEN";
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof JwtValidationException validation && validation.getErrors().stream().anyMatch(error -> "TOKEN_EXPIRED".equals(error.getErrorCode()))) {
                code = "TOKEN_EXPIRED";
                break;
            }
            if (cause instanceof OAuth2AuthenticationException oauth
                    && java.util.Set.of("SESSION_REVOKED", "SESSION_EXPIRED", "INVALID_TOKEN").contains(oauth.getError().getErrorCode())) {
                code = oauth.getError().getErrorCode();
            }
        }
        response.setHeader("WWW-Authenticate", "Bearer");
        write(response, 401, code, "Authentication failed or session is no longer valid.");
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception) throws IOException {
        write(response, 403, "ACCESS_DENIED", "Access denied.");
    }

    private void write(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        json.writeValue(response.getOutputStream(), ApiErrors.of(code, message));
    }
}
