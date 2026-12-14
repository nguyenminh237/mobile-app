package com.rinminh.backend_app.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.rinminh.backend_app.auth.service.TokenSecrets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
@Import(AuthFlowIT.TimeConfig.class)
class AuthFlowIT {
    private static final Queue<Map<String, Object>> CONTRACT_SAMPLES = new ConcurrentLinkedQueue<>();
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", MYSQL::getJdbcUrl);
        r.add("spring.datasource.username", MYSQL::getUsername);
        r.add("spring.datasource.password", MYSQL::getPassword);
    }
    @TestConfiguration static class TimeConfig {
        @Bean @Primary MutableClock testClock() { return new MutableClock(); }
    }
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @Autowired JwtEncoder encoder;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    private static final String PASSWORD = "  CorrectPass123  ";

    @AfterAll
    static void writeSanitizedContractEvidence() throws Exception {
        new ObjectMapper().writeValue(java.nio.file.Path.of("target/t04-http-examples.json").toFile(),
                Map.of("contractVersion", "1.1.0", "source", "AuthFlowIT real HTTP on MySQL Testcontainers", "tokensRedacted", true, "samples", CONTRACT_SAMPLES));
    }

    @BeforeEach
    void isolatedDatabaseAndExpiredRateWindows() {
        // HttpURLConnection may try to replay streamed POSTs on 401 and hide the JSON body.
        http.getRestTemplate().setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        // This JDBC connection is always the disposable container above, not DB_URL/.env.
        for (String table : List.of("refresh_tokens", "auth_sessions", "wallets", "users")) jdbc.update("DELETE FROM " + table);
        clock.advance(Duration.ofDays(10));
        clock.advance(Duration.ofNanos(-clock.instant().getNano()));
    }

    @Test
    void registerNormalizesEmailHashesExactPasswordAndDoesNotLoginOrCreateWallet() {
        var response = post("/api/v1/auth/register", Map.of("displayName", "  Người thử  ", "email", "  Demo@Example.test  ", "password", PASSWORD), null);
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        JsonNode body = response.getBody();
        assertThat(body.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "displayName", "email", "walletSetupRequired");
        assertThat(body.get("id").isTextual()).isTrue();
        assertThat(body.get("displayName").asText()).isEqualTo("Người thử");
        assertThat(body.get("email").asText()).isEqualTo("demo@example.test");
        assertThat(body.get("walletSetupRequired").asBoolean()).isTrue();
        String hash = jdbc.queryForObject("SELECT password_hash FROM users", String.class);
        assertThat(hash).isNotEqualTo(PASSWORD);
        assertThat(passwords.matches(PASSWORD, hash)).isTrue();
        assertThat(passwords.matches(PASSWORD.trim(), hash)).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM auth_sessions", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wallets", Integer.class)).isZero();
        error(post("/api/v1/auth/register", Map.of("displayName", "Other", "email", "DEMO@example.test", "password", PASSWORD), null), 409, "EMAIL_ALREADY_EXISTS");
    }

    @Test
    void loginReturnsOnlyTokensAndMeUsesPrincipalWithRealWalletSetupFlag() {
        JsonNode registered = register("first@example.test");
        JsonNode tokens = login("first@example.test");
        assertThat(tokens.fieldNames()).toIterable().containsExactlyInAnyOrder("accessToken", "refreshToken", "tokenType", "expiresIn", "sessionExpiresAt");
        assertThat(tokens.get("tokenType").asText()).isEqualTo("Bearer");
        assertThat(tokens.get("expiresIn").asLong()).isEqualTo(900);
        assertThat(Instant.parse(tokens.get("sessionExpiresAt").asText())).isEqualTo(clock.instant().plus(Duration.ofDays(7)));
        assertThat(tokens.get("refreshToken").asText()).matches("[A-Za-z0-9_-]{43}");
        assertThat(jdbc.queryForObject("SELECT token_hash FROM refresh_tokens", String.class)).isEqualTo(TokenSecrets.hash(refresh(tokens)));
        var me = get("/api/v1/me", access(tokens));
        assertThat(me.getStatusCode().value()).isEqualTo(200);
        assertThat(me.getBody().get("id")).isEqualTo(registered.get("id"));
        assertThat(me.getBody().get("walletSetupRequired").asBoolean()).isTrue();
        jdbc.update("INSERT INTO wallets(user_id,name,kind,opening_balance) VALUES (?, 'Read-only setup fixture', 'REGULAR', 0)", registered.get("id").asLong());
        assertThat(get("/api/v1/me", access(tokens)).getBody().get("walletSetupRequired").asBoolean()).isFalse();
        assertThat(me.getBody().get("walletSetupRequired").asBoolean()).isTrue();
        jdbc.update("INSERT INTO wallets(user_id,name,kind,opening_balance) VALUES (?,'Cash','REGULAR',0)", Long.valueOf(registered.get("id").asText()));
        assertThat(get("/api/v1/me", access(tokens)).getBody().get("walletSetupRequired").asBoolean()).isFalse();
        error(get("/api/v1/me?userId=999", access(tokens)), 400, "INVALID_REQUEST");
        error(post("/api/v1/voice/parse", null, access(tokens)), 415, "UNSUPPORTED_AUDIO_FORMAT"); // T10 now validates multipart input.
    }

    @Test
    void credentialsErrorsAreUniformAndLoginRateLimitHasRetryAfterAndClockReset() {
        register("login@example.test");
        for (int i = 0; i < 5; i++) error(post("/api/v1/auth/login", Map.of("email", "login@example.test", "password", "wrong"), null), 401, "INVALID_CREDENTIALS");
        var blocked = post("/api/v1/auth/login", Map.of("email", "login@example.test", "password", PASSWORD), null);
        error(blocked, 429, "RATE_LIMITED");
        assertThat(blocked.getHeaders().getFirst("Retry-After")).isEqualTo("60");
        error(post("/api/v1/auth/login", Map.of("email", "absent@example.test", "password", "wrong"), null), 401, "INVALID_CREDENTIALS");
        clock.advance(Duration.ofSeconds(60));
        assertThat(post("/api/v1/auth/login", Map.of("email", "login@example.test", "password", PASSWORD), null).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void malformedUnknownAndWrongTypedFieldsHaveSafeJsonErrors() {
        String marker = "SENSITIVE_INPUT_SHOULD_NOT_APPEAR";
        for (Object bad : List.of(
                "{\"email\":\"",
                "{\"email\":\"a@example.test\",\"email\":\"b@example.test\",\"password\":\"" + marker + "\"}",
                "{\"email\":\"a@example.test\",\"password\":123}",
                Map.of("email", "bad-email", "password", marker),
                Map.of("email", "a@example.test", "password", marker, "userId", "999"))) {
            var response = post("/api/v1/auth/login", bad, null);
            error(response, 400, "INVALID_REQUEST");
            assertThat(response.getBody().toString()).doesNotContain(marker, "passwordHash", "SQLException", "stackTrace");
        }
        error(post("/api/v1/auth/register", Map.of("email", "byte@example.test", "displayName", "Test", "password", "á".repeat(37)), null), 400, "INVALID_REQUEST");
        assertThat(post("/api/v1/auth/register", Map.of("email", "byte@example.test", "displayName", "Test", "password", "á".repeat(36)), null).getStatusCode().value()).isEqualTo(201);
        error(post("/api/v1/auth/refresh", Map.of("refreshToken", "unknown", "sessionId", "injected"), null), 400, "INVALID_REQUEST");
        error(get("/api/v1/me", null), 401, "INVALID_TOKEN");
    }

    @Test
    void rotationKeepsAbsoluteExpiryAndReuseCommitsRevocation() {
        register("rotate@example.test");
        clock.advance(Duration.ofNanos(123456789));
        JsonNode original = login("rotate@example.test");
        clock.advance(Duration.ofMinutes(5));
        var rotated = post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(original)), "expired-or-invalid-bearer-ignored-on-public-route");
        assertThat(rotated.getStatusCode().value()).isEqualTo(200);
        JsonNode next = rotated.getBody();
        assertThat(refresh(next)).isNotEqualTo(refresh(original));
        assertThat(next.get("sessionExpiresAt")).isEqualTo(original.get("sessionExpiresAt"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens WHERE consumed_at IS NOT NULL", Integer.class)).isEqualTo(1);
        error(post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(original)), null), 401, "REFRESH_REUSE_DETECTED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM auth_sessions WHERE revoked_at IS NOT NULL", Integer.class)).isEqualTo(1);
        error(get("/api/v1/me", access(next)), 401, "SESSION_REVOKED");
        error(post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(next)), null), 401, "SESSION_REVOKED");
    }

    @Test
    void accessExpiryAllowsRefreshButAbsoluteSessionExpiryDoesNot() {
        register("expire@example.test");
        JsonNode original = login("expire@example.test");
        clock.advance(Duration.ofSeconds(931));
        error(get("/api/v1/me", access(original)), 401, "TOKEN_EXPIRED");
        var rotated = post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(original)), null);
        assertThat(rotated.getStatusCode().value()).isEqualTo(200);
        assertThat(get("/api/v1/me", access(rotated.getBody())).getStatusCode().value()).isEqualTo(200);
        clock.advance(Duration.ofDays(7));
        error(post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(rotated.getBody())), null), 401, "SESSION_EXPIRED");
    }

    @Test
    void logoutRevokesOnlyCurrentSessionAndNeverReturnsABodyOrCookie() {
        register("logout@example.test");
        JsonNode first = login("logout@example.test");
        JsonNode second = login("logout@example.test");
        error(post("/api/v1/auth/logout", Map.of("userId", "999"), access(first)), 400, "INVALID_REQUEST");
        var response = post("/api/v1/auth/logout", null, access(first));
        assertThat(response.getStatusCode().value()).isEqualTo(204);
        assertThat(response.getBody()).isNull();
        assertThat(response.getHeaders().get("Set-Cookie")).isNull();
        error(get("/api/v1/me", access(first)), 401, "SESSION_REVOKED");
        error(post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(first)), null), 401, "SESSION_REVOKED");
        assertThat(get("/api/v1/me", access(second)).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void invalidSignatureIssuerAudienceAlgorithmAndForeignSessionCannotAuthenticate() throws Exception {
        JsonNode userA = register("a@example.test");
        JsonNode a = login("a@example.test");
        JsonNode userB = register("b@example.test");
        JsonNode b = login("b@example.test");
        var claims = SignedJWT.parse(access(a)).getJWTClaimsSet();
        String sidA = claims.getStringClaim("sid");
        String sidB = SignedJWT.parse(access(b)).getJWTClaimsSet().getStringClaim("sid");
        for (String invalid : List.of(
                signed(userA.get("id").asText(), sidA, "wrong-issuer", "personal-finance-mobile"),
                signed(userA.get("id").asText(), sidA, "personal-finance-api", "wrong-audience"),
                signed(userA.get("id").asText(), sidB, "personal-finance-api", "personal-finance-mobile"),
                signed(userB.get("id").asText(), sidA, "personal-finance-api", "personal-finance-mobile"),
                signed(userA.get("id").asText(), UUID.randomUUID().toString(), "personal-finance-api", "personal-finance-mobile"),
                new PlainJWT(claims).serialize(),
                tamper(access(a)))) {
            error(get("/api/v1/me", invalid), 401, "INVALID_TOKEN");
        }
        assertThat(get("/api/v1/me", access(a)).getBody().get("id")).isEqualTo(userA.get("id"));
        assertThat(get("/api/v1/me", access(b)).getBody().get("id")).isEqualTo(userB.get("id"));
    }

    @Test
    void twoConcurrentRefreshesOfOneTokenIssueOnceThenRevokeOnReuse() throws Exception {
        register("race@example.test");
        JsonNode original = login("race@example.test");
        CyclicBarrier barrier = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<ResponseEntity<JsonNode>> action = () -> {
                barrier.await(10, TimeUnit.SECONDS);
                return post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(original)), null);
            };
            Future<ResponseEntity<JsonNode>> one = executor.submit(action);
            Future<ResponseEntity<JsonNode>> two = executor.submit(action);
            var responses = List.of(one.get(20, TimeUnit.SECONDS), two.get(20, TimeUnit.SECONDS));
            assertThat(responses).extracting(r -> r.getStatusCode().value()).containsExactlyInAnyOrder(200, 401);
            JsonNode issued = responses.stream().filter(r -> r.getStatusCode().value() == 200).findFirst().orElseThrow().getBody();
            error(responses.stream().filter(r -> r.getStatusCode().value() == 401).findFirst().orElseThrow(), 401, "REFRESH_REUSE_DETECTED");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refresh_tokens", Integer.class)).isEqualTo(2);
            error(get("/api/v1/me", access(issued)), 401, "SESSION_REVOKED");
        }
    }

    @Test
    void refreshLimitIsPerSessionWithRetryAfterAndClockReset() {
        register("limit@example.test");
        JsonNode current = login("limit@example.test");
        for (int i = 0; i < 30; i++) {
            var response = post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(current)), null);
            assertThat(response.getStatusCode().value()).isEqualTo(200);
            current = response.getBody();
        }
        var limited = post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(current)), null);
        error(limited, 429, "RATE_LIMITED");
        assertThat(limited.getHeaders().getFirst("Retry-After")).isEqualTo("60");
        clock.advance(Duration.ofMinutes(1));
        assertThat(post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(current)), null).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void accessClockSkewIsLimitedAndNeverExtendsTheAbsoluteSessionDeadline() throws Exception {
        JsonNode user = register("skew@example.test");
        JsonNode original = login("skew@example.test");
        clock.advance(Duration.ofSeconds(900));
        assertThat(get("/api/v1/me", access(original)).getStatusCode().value()).isEqualTo(200);
        clock.advance(Duration.ofSeconds(30));
        error(get("/api/v1/me", access(original)), 401, "TOKEN_EXPIRED");
        Instant deadline = Instant.parse(original.get("sessionExpiresAt").asText());
        clock.advance(Duration.between(clock.instant(), deadline.minusSeconds(15)));
        var nearEnd = post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(original)), null);
        assertThat(nearEnd.getStatusCode().value()).isEqualTo(200);
        assertThat(nearEnd.getBody().get("expiresIn").asLong()).isEqualTo(15);
        assertThat(nearEnd.getBody().get("sessionExpiresAt")).isEqualTo(original.get("sessionExpiresAt"));
        clock.advance(Duration.ofSeconds(15));
        error(get("/api/v1/me", access(nearEnd.getBody())), 401, "SESSION_EXPIRED");
        String sid = SignedJWT.parse(access(original)).getJWTClaimsSet().getStringClaim("sid");
        error(get("/api/v1/me", signed(user.get("id").asText(), sid, "personal-finance-api", "personal-finance-mobile")), 401, "SESSION_EXPIRED");
    }

    @Test
    void authRequestAndResponseLogsDoNotContainPasswordsOrRawTokens() {
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        var capture = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        capture.start();
        logger.addAppender(capture);
        try {
            register("log-safety@example.test");
            JsonNode original = login("log-safety@example.test");
            var response = post("/api/v1/auth/refresh", Map.of("refreshToken", refresh(original)), null);
            assertThat(response.getStatusCode().value()).isEqualTo(200);
            String invalidSecret = "DoNotLogInvalidCredential42";
            error(post("/api/v1/auth/register", Map.of("displayName", "Test", "email", "rejected@example.test", "password", invalidSecret.repeat(4)), null), 400, "INVALID_REQUEST");
            error(post("/api/v1/auth/login", "{\"password\":\"" + invalidSecret + "\",\"email\":", null), 400, "INVALID_REQUEST");
            var messages = capture.list.stream().filter(event -> event.getThreadName().contains("-exec-"))
                    .map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage).toList();
            assertThat(messages).anyMatch(message -> message.startsWith("HTTP method="));
            String all = String.join("\n", messages);
            boolean leaked = List.of(PASSWORD, invalidSecret, access(original), refresh(original), access(response.getBody()), refresh(response.getBody()))
                    .stream().anyMatch(all::contains);
            assertThat(leaked).as("Server logs must not include credentials or raw tokens").isFalse();
        } finally {
            logger.detachAppender(capture);
            capture.stop();
        }
    }

    @Test
    void registerAccepts100UnicodeCodePointsAndRejects101() {
        assertThat(post("/api/v1/auth/register", Map.of("displayName", "😀".repeat(100), "email", "unicode@example.test", "password", PASSWORD), null).getStatusCode().value()).isEqualTo(201);
        error(post("/api/v1/auth/register", Map.of("displayName", "😀".repeat(101), "email", "too-long@example.test", "password", PASSWORD), null), 400, "INVALID_REQUEST");
    }

    @Test
    void registrationCountsEachRequestOnceAndResetsAfterTheConfiguredWindow() {
        for (int i = 0; i < 5; i++) register("registration-limit-" + i + "@example.test");
        var blocked = post("/api/v1/auth/register", Map.of("displayName", "Test", "email", "blocked-register@example.test", "password", PASSWORD), null);
        error(blocked, 429, "RATE_LIMITED");
        assertThat(blocked.getHeaders().getFirst("Retry-After")).isEqualTo("60");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(5);
        clock.advance(Duration.ofSeconds(61));
        register("registration-after-window@example.test");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(6);
    }

    private JsonNode register(String email) {
        var response = post("/api/v1/auth/register", Map.of("displayName", "Test user", "email", email, "password", PASSWORD), null);
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        return response.getBody();
    }
    private JsonNode login(String email) {
        var response = post("/api/v1/auth/login", Map.of("email", email, "password", PASSWORD), null);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        assertThat(response.getHeaders().get("Set-Cookie")).isNull();
        return response.getBody();
    }
    private static String access(JsonNode tokens) { return tokens.get("accessToken").asText(); }
    private static String refresh(JsonNode tokens) { return tokens.get("refreshToken").asText(); }
    private ResponseEntity<JsonNode> get(String path, String bearer) { return request(path, HttpMethod.GET, null, bearer); }
    private ResponseEntity<JsonNode> post(String path, Object body, String bearer) { return request(path, HttpMethod.POST, body, bearer); }
    private ResponseEntity<JsonNode> request(String path, HttpMethod method, Object body, String bearer) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (bearer != null) headers.setBearerAuth(bearer);
        var response = http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
        JsonNode sample = response.getBody() == null ? null : response.getBody().deepCopy();
        if (sample instanceof com.fasterxml.jackson.databind.node.ObjectNode object) {
            if (object.has("accessToken")) object.put("accessToken", "redacted-test-access-token");
            if (object.has("refreshToken")) object.put("refreshToken", "redacted-test-refresh-token");
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("path", path.split("\\?", 2)[0]);
        evidence.put("method", method.name().toLowerCase(Locale.ROOT));
        evidence.put("status", response.getStatusCode().value());
        evidence.put("body", sample);
        CONTRACT_SAMPLES.add(evidence);
        return response;
    }
    private void error(ResponseEntity<JsonNode> response, int status, String code) {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getBody().get("code").asText()).isEqualTo(code);
        assertThat(response.getBody().get("fieldErrors").isArray()).isTrue();
        assertThat(response.getBody().get("traceId").asText()).isEqualTo(response.getHeaders().getFirst("X-Trace-Id"));
        assertThat(response.getBody().fieldNames()).toIterable().containsExactlyInAnyOrder("code", "message", "fieldErrors", "traceId");
    }
    private String signed(String subject, String sid, String issuer, String audience) {
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(issuer).subject(subject).audience(List.of(audience))
                .issuedAt(clock.instant()).expiresAt(clock.instant().plusSeconds(900))
                .claim("sid", sid).id(UUID.randomUUID().toString()).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
    private String tamper(String token) {
        String[] parts = token.split("\\.");
        parts[2] = (parts[2].startsWith("A") ? "B" : "A") + parts[2].substring(1);
        return String.join(".", parts);
    }
}
