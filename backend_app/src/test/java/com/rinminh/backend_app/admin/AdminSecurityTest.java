package com.rinminh.backend_app.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rinminh.backend_app.auth.service.AuthSessionService;
import com.rinminh.backend_app.common.config.SecurityConfig;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.SecurityErrorHandler;
import com.rinminh.backend_app.user.enums.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real production filter chain; test-only controller and mocked DB/session boundary. */
@SpringJUnitConfig(AdminSecurityTest.Config.class)
@WebAppConfiguration
class AdminSecurityTest {
    @TestConfiguration @EnableWebSecurity @EnableWebMvc
    @Import({SecurityConfig.class, SecurityErrorHandler.class, Probe.class})
    static class Config {
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
        @Bean AuthSessionService sessions() { return mock(AuthSessionService.class); }
        @Bean JwtDecoder decoder() { return mock(JwtDecoder.class); }
    }
    @RestController static class Probe {
        @GetMapping("/api/v1/admin/probe") String admin() { return "ok"; }
        @GetMapping("/api/v1/me") String me() { return "own profile"; }
    }
    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy chain;
    @Autowired JwtDecoder decoder;
    @Autowired AuthSessionService sessions;
    MockMvc http;
    @BeforeEach void setup() {
        reset(sessions, decoder);
        http = MockMvcBuilders.webAppContextSetup(context).addFilters(chain).build();
        when(decoder.decode("test-token")).thenReturn(Jwt.withTokenValue("test-token")
                .header("alg", "HS256").subject("1").claim("sid", "test-session")
                .claim("role", "ADMIN").build());
    }
    @Test void missingBearerIs401() throws Exception {
        http.perform(get("/api/v1/admin/probe")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        verifyNoInteractions(sessions);
    }
    @Test void userIs403EvenIfJwtClaimsAdmin() throws Exception {
        when(sessions.requireActive(1L,"test-session")).thenReturn(UserRole.USER);
        http.perform(get("/api/v1/admin/probe").header("Authorization","Bearer test-token"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
    @Test void authorityIsReReadOnEveryRequest() throws Exception {
        when(sessions.requireActive(1L,"test-session")).thenReturn(UserRole.ADMIN, UserRole.USER);
        http.perform(get("/api/v1/admin/probe").header("Authorization","Bearer test-token")).andExpect(status().isOk());
        http.perform(get("/api/v1/admin/probe").header("Authorization","Bearer test-token")).andExpect(status().isForbidden());
        verify(sessions,times(2)).requireActive(1L,"test-session");
    }
    @Test void revokedSessionIs401EvenForAdminClaim() throws Exception {
        when(sessions.requireActive(1L,"test-session")).thenThrow(ApiException.unauthorized("SESSION_REVOKED"));
        http.perform(get("/api/v1/admin/probe").header("Authorization","Bearer test-token"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_REVOKED"));
    }
    @Test void userKeepsAccessToPersonalEndpointsAndUnknownRoutesStayDenied() throws Exception {
        when(sessions.requireActive(1L,"test-session")).thenReturn(UserRole.USER);
        http.perform(get("/api/v1/me").header("Authorization","Bearer test-token")).andExpect(status().isOk());
        http.perform(get("/anything").header("Authorization","Bearer test-token")).andExpect(status().isForbidden());
    }
}
