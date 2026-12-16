package com.rinminh.backend_app.common.config;

import com.rinminh.backend_app.auth.service.AuthSessionService;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.security.SecurityErrorHandler;
import java.util.List;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AuthSessionService sessions, SecurityErrorHandler errors) throws Exception {
        var resolver = new DefaultBearerTokenResolver();
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/swagger-ui.html", "/swagger-ui/**", "/openapi.json", "/v3/api-docs/swagger-config", "/admin-openapi.json", "/admin-swagger.html").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/refresh").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/me").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/logout").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/wallets", "/api/v1/wallets/{id}", "/api/v1/categories").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/wallets", "/api/v1/wallets/{id}/close").authenticated()
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/wallets/{id}").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/transactions", "/api/v1/transactions/{id}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/transactions").authenticated()
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/transactions/{id}").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/transactions/{id}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/transfers").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/transfers", "/api/v1/activities").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/goals", "/api/v1/goals/{id}", "/api/v1/goals/{id}/entries").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/goals", "/api/v1/goals/{id}/entries", "/api/v1/goals/{id}/archive").authenticated()
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/goals/{id}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/goals/{id}/restore").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/overview", "/api/v1/reports/monthly").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/voice/parse").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/budgets", "/api/v1/recurring-expenses").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/budgets/{month}/{categoryCode}", "/api/v1/recurring-expenses/{id}").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/budgets/{month}/{categoryCode}", "/api/v1/recurring-expenses/{id}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/recurring-expenses", "/api/v1/recurring-expenses/{id}/occurrences/{dueOn}/confirm",
                                "/api/v1/recurring-expenses/{id}/occurrences/{dueOn}/skip").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/overview", "/api/v1/reports/monthly").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(ex -> ex.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                .oauth2ResourceServer(oauth -> oauth.authenticationEntryPoint(errors).accessDeniedHandler(errors)
                        .bearerTokenResolver(request -> {
                            boolean publicAuth = "POST".equals(request.getMethod()) && Set.of("/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/refresh").contains(request.getServletPath());
                            if (publicAuth || ("GET".equals(request.getMethod()) && "/actuator/health".equals(request.getServletPath()))) return null;
                            String path = request.getServletPath();
                            if ("GET".equals(request.getMethod()) && (path.startsWith("/swagger-ui/")
                                    || Set.of("/swagger-ui.html", "/openapi.json", "/v3/api-docs/swagger-config", "/admin-openapi.json", "/admin-swagger.html").contains(path))) return null;
                            return resolver.resolve(request);
                        })
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(token -> {
                            Long userId = Long.valueOf(token.getSubject());
                            String sessionId = token.getClaimAsString("sid");
                            com.rinminh.backend_app.user.enums.UserRole role;
                            try { role = sessions.requireActive(userId, sessionId); }
                            catch (ApiException ex) { throw new OAuth2AuthenticationException(new OAuth2Error(ex.code())); }
                            return UsernamePasswordAuthenticationToken.authenticated(new AuthenticatedUser(userId, sessionId), null,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + role.name())));
                        })))
                .build();
    }
}
