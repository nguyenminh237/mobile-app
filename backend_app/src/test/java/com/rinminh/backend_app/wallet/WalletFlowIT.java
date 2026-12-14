package com.rinminh.backend_app.wallet;

import com.fasterxml.jackson.databind.*;
import com.rinminh.backend_app.auth.MutableClock;
import com.rinminh.backend_app.common.idempotency.service.IdempotencyService;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
@Import(WalletFlowIT.TimeConfig.class)
class WalletFlowIT {
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", MYSQL::getJdbcUrl);
        r.add("spring.datasource.username", MYSQL::getUsername);
        r.add("spring.datasource.password", MYSQL::getPassword);
    }
    @TestConfiguration static class TimeConfig {
        @Bean @Primary MutableClock testClock() { return new MutableClock(); }
    }
    private static final Queue<Map<String, Object>> SAMPLES = new ConcurrentLinkedQueue<>();
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @Autowired PlatformTransactionManager manager;
    @SpyBean IdempotencyService idempotency;
    private IdempotencyService idempotencyTarget;
    private String token;
    private long owner;

    @BeforeEach void setup() {
        idempotencyTarget = org.springframework.test.util.AopTestUtils.getUltimateTargetObject(idempotency);
        reset(idempotencyTarget);
        http.getRestTemplate().setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        // Only this class's disposable MySQL; never the Compose/user volume or .env.
        for (String table : List.of("goal_entries", "savings_goals", "transactions", "transfers", "idempotency_requests", "refresh_tokens", "auth_sessions", "wallets", "users")) {
            jdbc.update("DELETE FROM " + table);
        }
        jdbc.update("UPDATE categories SET active=true");
        clock.advance(Duration.ofDays(10));
        token = account("owner@example.test");
        owner = jdbc.queryForObject("SELECT id FROM users WHERE email='owner@example.test'", Long.class);
    }

    @AfterAll static void evidence() throws Exception {
        new ObjectMapper().writeValue(Path.of("target/t05-http-examples.json").toFile(), Map.of(
                "contractVersion", "1.1.0", "tokensRedacted", true,
                "source", "WalletFlowIT real HTTP on isolated MySQL 8.0.36", "samples", SAMPLES));
    }

    @Test void threeWalletsSumToOneMillionAndMeFlagChanges() {
        assertThat(call("GET", "/api/v1/me", null, token, null).getBody().get("walletSetupRequired").asBoolean()).isTrue();
        for (var input : List.of(input("BIDV", "300000"), input("MB Bank", "500000"), input("Cash", "200000"))) {
            var r = create(input, key());
            assertThat(r.getStatusCode().value()).isEqualTo(201);
            var w = r.getBody();
            assertThat(w.get("id").isTextual()).isTrue();
            assertThat(w.get("openingBalance")).isEqualTo(w.get("balance"));
            assertThat(w.get("balance")).isEqualTo(w.get("available"));
            assertThat(w.get("allocated").asText()).isEqualTo("0");
            assertThat(w.get("closedAt").isNull()).isTrue();
            assertThat(w.get("currency").asText()).isEqualTo("VND");
            assertThat(w.get("version").asLong()).isZero();
            assertThat(w.get("createdAt").asText()).endsWith("Z");
            assertThat(w.get("updatedAt").asText()).endsWith("Z");
            assertThat(call("GET", path(w), null, token, null).getBody()).isEqualTo(w);
        }
        var list = call("GET", "/api/v1/wallets", null, token, null).getBody().get("items");
        assertThat(list.size()).isEqualTo(3);
        long sum = 0;
        for (var w : list) sum += Long.parseLong(w.get("balance").asText());
        assertThat(sum).isEqualTo(1000000);
        assertThat(call("GET", "/api/v1/me", null, token, null).getBody().get("walletSetupRequired").asBoolean()).isFalse();
    }

    @Test void ownershipAndSecurityUsePrincipalAndHideForeignIds() {
        var w = created("Private", "0");
        String other = account("other@example.test");
        error(call("GET", path(w), null, other, null), 404, "RESOURCE_NOT_FOUND");
        error(call("PATCH", path(w), Map.of("name", "Stolen", "version", 0), other, null), 404, "RESOURCE_NOT_FOUND");
        error(call("POST", path(w)+"/close", Map.of("version", 0), other, null), 404, "RESOURCE_NOT_FOUND");
        error(call("GET", "/api/v1/wallets/9223372036854775807", null, token, null), 404, "RESOURCE_NOT_FOUND");
        assertThat(call("GET", "/api/v1/wallets", null, other, null).getBody().get("items").size()).isZero();
        for (String path : List.of("/api/v1/wallets", path(w), "/api/v1/categories")) error(call("GET", path, null, null, null), 401, "INVALID_TOKEN");
        error(call("POST", "/api/v1/wallets", input("No auth", "0"), null, key()), 401, "INVALID_TOKEN");
        error(call("DELETE", path(w), null, token, null), 403, "ACCESS_DENIED");
        error(call("POST", "/api/v1/voice/parse", null, token, null), 415, "UNSUPPORTED_AUDIO_FORMAT");
        assertThat(call("GET", path(w), null, token, null).getBody()).isEqualTo(w);
    }

    @Test void strictCreateValidationAndUnicodeNameLimits() {
        for (Object money : List.of("-1", "01", "1.5", "1,000", " 1", "1000000000000000", 123, true)) {
            error(create(Map.of("name", "Bad", "kind", "REGULAR", "openingBalance", money), key()), 400, "INVALID_REQUEST");
        }
        for (Object body : List.of(
                Map.of("name", " ", "kind", "REGULAR", "openingBalance", "0"),
                Map.of("name", "Bad", "kind", 0, "openingBalance", "0"),
                Map.of("name", "Bad", "kind", "UNKNOWN", "openingBalance", "0"),
                Map.of("name", "Bad", "openingBalance", "0"),
                Map.of("name", "Bad", "kind", "REGULAR", "openingBalance", "0", "userId", "1"),
                "{\"name\":\"A\",\"name\":\"B\",\"kind\":\"REGULAR\",\"openingBalance\":\"0\"}",
                "{\"name\":\"Bad\",\"kind\":\"REGULAR\",\"openingBalance\":null}")) {
            error(create(body, key()), 400, "INVALID_REQUEST");
        }
        assertThat(create(input("😀".repeat(80), "999999999999999"), key()).getStatusCode().value()).isEqualTo(201);
        error(create(input("😀".repeat(81), "0"), key()), 400, "INVALID_REQUEST");
        assertThat(created("  Trimmed  ", "0").get("name").asText()).isEqualTo("Trimmed");
        for (String invalid : List.of("", "not-uuid", "00000000-0000-1000-8000-000000000000")) error(create(input("Key", "0"), invalid), 400, "INVALID_REQUEST");
        error(create(input("Missing", "0"), null), 400, "INVALID_REQUEST");
    }

    @Test void renameImmutableFieldsVersionsAndDuplicateNames() {
        var w = created("Cash", "0");
        var updated = call("PATCH", path(w), Map.of("name", "  Wallet  ", "version", 0), token, null);
        assertThat(updated.getStatusCode().value()).isEqualTo(200);
        assertThat(updated.getBody().get("name").asText()).isEqualTo("Wallet");
        assertThat(updated.getBody().get("version").asLong()).isEqualTo(1);
        error(call("PATCH", path(w), Map.of("name", "Stale", "version", 0), token, null), 409, "STALE_RESOURCE");
        for (String immutable : List.of("openingBalance", "kind", "balance", "userId", "closedAt")) {
            error(call("PATCH", path(w), Map.of("name", "Changed", "version", 1, immutable, "0"), token, null), 400, "INVALID_REQUEST");
        }
        for (Object v : List.of("1", 1.5, -1, true)) error(call("PATCH", path(w), Map.of("name", "Bad", "version", v), token, null), 400, "INVALID_REQUEST");
        error(call("PATCH", path(w), Map.of("name", "Bad"), token, null), 400, "INVALID_REQUEST");
        error(create(input("wallet", "0"), key()), 409, "CONCURRENT_MODIFICATION");
        var second = created("Other", "0");
        error(call("PATCH", path(second), Map.of("name", "WALLET", "version", 0), token, null), 409, "CONCURRENT_MODIFICATION");
        String other = account("other@example.test");
        assertThat(call("POST", "/api/v1/wallets", input("Wallet", "0"), other, key()).getStatusCode().value()).isEqualTo(201);
    }

    @Test void closeRequiresZeroPreservesHistoryAndFiltersClosedWallets() {
        var funded = created("Funded", "10");
        error(call("POST", path(funded)+"/close", Map.of("version", 0), token, null), 409, "WALLET_NOT_EMPTY");
        var empty = created("Empty", "0");
        var closed = call("POST", path(empty)+"/close", Map.of("version", 0), token, null).getBody();
        assertThat(closed.get("closedAt").asText()).endsWith("Z");
        assertThat(closed.get("version").asLong()).isEqualTo(1);
        assertThat(call("GET", path(empty), null, token, null).getBody()).isEqualTo(closed);
        error(call("POST", path(empty)+"/close", Map.of("version", 0), token, null), 409, "STALE_RESOURCE");
        assertThat(call("POST", path(empty)+"/close", Map.of("version", 1), token, null).getBody()).isEqualTo(closed);
        assertThat(call("GET", "/api/v1/wallets", null, token, null).getBody().get("items").size()).isEqualTo(1);
        assertThat(call("GET", "/api/v1/wallets?includeClosed=true", null, token, null).getBody().get("items").size()).isEqualTo(2);
        assertThat(count("wallets")).isEqualTo(2);
        error(create(input("EMPTY", "0"), key()), 409, "CONCURRENT_MODIFICATION");
    }

    @Test void categorySeedFilterOrderingAndInactiveExclusion() {
        var all = call("GET", "/api/v1/categories", null, token, null);
        assertThat(all.getBody().get("items").size()).isEqualTo(11);
        assertThat(call("GET", "/api/v1/categories?type=INCOME", null, token, null).getBody().get("items").size()).isEqualTo(4);
        var expense = call("GET", "/api/v1/categories?type=EXPENSE", null, token, null).getBody().get("items");
        assertThat(expense.size()).isEqualTo(7);
        assertThat(expense.get(0).get("code").asText()).isEqualTo("FOOD");
        assertThat(expense.get(0).get("label").asText()).isEqualTo("Ăn uống");
        jdbc.update("UPDATE categories SET active=false WHERE code='FOOD'");
        assertThat(call("GET", "/api/v1/categories?type=EXPENSE", null, token, null).getBody().get("items").size()).isEqualTo(6);
    }

    @Test void pathAndQueryValuesAreStrict() {
        for (String query : List.of("?includeClosed=1", "?includeClosed=TRUE", "?includeClosed=", "?includeClosed=true&includeClosed=false", "?userId=1")) {
            error(call("GET", "/api/v1/wallets"+query, null, token, null), 400, "INVALID_REQUEST");
        }
        for (String id : List.of("0", "-1", "01", "abc", "9223372036854775808")) error(call("GET", "/api/v1/wallets/"+id, null, token, null), 400, "INVALID_REQUEST");
        for (String query : List.of("?type=income", "?type=TRANSFER", "?type=", "?type=INCOME&type=EXPENSE", "?other=1")) {
            error(call("GET", "/api/v1/categories"+query, null, token, null), 400, "INVALID_REQUEST");
        }
        var w = created("Strict", "0");
        error(call("GET", path(w)+"?owner=1", null, token, null), 400, "INVALID_REQUEST");
    }

    @Test void retryReturnsOriginalSnapshotWithNormalizedPayloadAndPerOwnerKeys() {
        String key = key();
        var original = create(input("  Original  ", "0"), key).getBody();
        assertThat(create("{\"openingBalance\":\"0\",\"kind\":\"REGULAR\",\"name\":\"Original\"}", key.toUpperCase(Locale.ROOT)).getBody()).isEqualTo(original);
        call("PATCH", path(original), Map.of("name", "Renamed", "version", 0), token, null);
        call("POST", path(original)+"/close", Map.of("version", 1), token, null);
        var retry = create(input("Original", "0"), key);
        assertThat(retry.getStatusCode().value()).isEqualTo(201);
        assertThat(retry.getBody()).isEqualTo(original);
        error(create(input("Changed", "0"), key), 409, "IDEMPOTENCY_KEY_REUSED");
        error(create(input("Original", "1"), key), 409, "IDEMPOTENCY_KEY_REUSED");
        String other = account("other@example.test");
        assertThat(call("POST", "/api/v1/wallets", input("Original", "0"), other, key).getStatusCode().value()).isEqualTo(201);
        assertThat(count("wallets")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_requests WHERE response_status IS NULL OR response_body IS NULL", Integer.class)).isZero();
    }

    @Test void sameKeyDifferentOperationFingerprintConflicts() {
        // Seed another operation's committed idempotency result without implementing that operation's API.
        String key = key();
        String hash = idempotency.fingerprint("POST", "/api/v1/transactions", input("Path", "0"));
        jdbc.update("INSERT INTO idempotency_requests(user_id,request_key,request_hash,response_status,response_body) VALUES (?,?,?,201,'{}')", owner, key, hash);
        error(create(input("Path", "0"), key), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(count("wallets")).isZero();
    }

    @Test void errorsRollbackReservationAndRetryAfterFixWorks() {
        var existing = created("Duplicate", "0");
        String retryKey = key();
        error(create(input("duplicate", "0"), retryKey), 409, "CONCURRENT_MODIFICATION");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_requests WHERE request_key=?", Integer.class, retryKey)).isZero();
        call("PATCH", path(existing), Map.of("name", "Freed", "version", 0), token, null);
        assertThat(create(input("duplicate", "0"), retryKey).getStatusCode().value()).isEqualTo(201);

        String failureKey = key();
        doThrow(new IllegalStateException("Injected after wallet insert")).when(idempotencyTarget).complete(any(), eq(201), any());
        error(create(input("Rollback", "10"), failureKey), 500, "INTERNAL_ERROR");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wallets WHERE name='Rollback'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_requests WHERE request_key=?", Integer.class, failureKey)).isZero();
        reset(idempotencyTarget);
        assertThat(create(input("Rollback", "10"), failureKey).getStatusCode().value()).isEqualTo(201);
    }

    @Test void concurrentSameKeyCreatesOneWalletAndReturnsIdenticalSuccess() throws Exception {
        String key = key();
        var pair = parallel(() -> create(input("Concurrent", "100"), key), () -> create(input("Concurrent", "100"), key));
        assertThat(pair).allSatisfy(r -> assertThat(r.getStatusCode().value()).isEqualTo(201));
        assertThat(pair.get(0).getBody()).isEqualTo(pair.get(1).getBody());
        assertThat(count("wallets")).isEqualTo(1);
        assertThat(count("idempotency_requests")).isEqualTo(1);
    }

    @Test void commonReservationUniqueConflictRollsBackBeforeReplay() throws Exception {
        var original = created("Replay fixture", "0");
        String key = key();
        String hash = idempotency.fingerprint("POST", "/test/reservation", input("Replay", "0"));
        var collisions = new java.util.concurrent.atomic.AtomicInteger();
        Supplier<ResponseEntity<JsonNode>> contender = () -> {
            try {
                return new TransactionTemplate(manager).execute(status -> {
                    var reservation = idempotency.reserve(owner, key, hash);
                    idempotency.complete(reservation, 201, original);
                    return ResponseEntity.status(201).body(original);
                });
            } catch (com.rinminh.backend_app.common.idempotency.service.IdempotencyCollisionException ex) {
                collisions.incrementAndGet();
                return ResponseEntity.status(201).body(idempotency.replay(owner, key, hash, 201, JsonNode.class).orElseThrow());
            }
        };
        var pair = parallel(contender, contender);
        assertThat(pair).allSatisfy(r -> assertThat(r.getBody()).isEqualTo(original));
        assertThat(collisions.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_requests WHERE request_key=?", Integer.class, key)).isEqualTo(1);
        assertThat(count("wallets")).isEqualTo(1);
    }

    @Test void concurrentDuplicateNamesAndStaleRenamesDoNotOverwrite() throws Exception {
        var creates = parallel(() -> create(input("Same", "0"), key()), () -> create(input("SAME", "0"), key()));
        assertThat(creates.stream().map(r -> r.getStatusCode().value())).containsExactlyInAnyOrder(201, 409);
        assertThat(count("wallets")).isEqualTo(1);
        assertThat(count("idempotency_requests")).isEqualTo(1);
        var w = creates.stream().filter(r -> r.getStatusCode().value()==201).findFirst().orElseThrow().getBody();
        var renames = parallel(() -> call("PATCH", path(w), Map.of("name", "First", "version", 0), token, null),
                () -> call("PATCH", path(w), Map.of("name", "Second", "version", 0), token, null));
        assertThat(renames.stream().map(r -> r.getStatusCode().value())).containsExactlyInAnyOrder(200, 409);
        error(renames.stream().filter(r -> r.getStatusCode().value()==409).findFirst().orElseThrow(), 409, "STALE_RESOURCE");
        assertThat(call("GET", path(w), null, token, null).getBody().get("version").asLong()).isEqualTo(1);
    }

    @Test void balanceFormulaUsesAllSourcesExcludesDeletedAndDoesNotMultiplyJoins() {
        var w = create(Map.of("name", "Savings", "kind", "SAVINGS", "openingBalance", "1000"), key()).getBody();
        var other = created("Other", "500");
        long id = w.get("id").asLong(), otherId = other.get("id").asLong();
        ledger(id, "INCOME", "100", false); ledger(id, "INCOME", "200", false);
        ledger(id, "EXPENSE", "50", false); ledger(id, "INCOME", "999", true);
        jdbc.update("INSERT INTO transfers(source_wallet_id,destination_wallet_id,amount,occurred_on) VALUES (?,?,100,'2026-01-01')", otherId, id);
        jdbc.update("INSERT INTO transfers(source_wallet_id,destination_wallet_id,amount,occurred_on) VALUES (?,?,20,'2026-01-01')", id, otherId);
        jdbc.update("INSERT INTO savings_goals(user_id,wallet_id,name,target_amount,deadline) VALUES (?,?,'Goal',2000,'2030-01-01')", owner, id);
        long goal = jdbc.queryForObject("SELECT id FROM savings_goals WHERE wallet_id=?", Long.class, id);
        jdbc.update("INSERT INTO goal_entries(goal_id,type,amount) VALUES (?,'ALLOCATE',300),(?,'ALLOCATE',200),(?,'RELEASE',50)", goal, goal, goal);
        var detail = call("GET", path(w), null, token, null).getBody();
        assertThat(detail.get("balance").asText()).isEqualTo("1330");
        assertThat(detail.get("allocated").asText()).isEqualTo("450");
        assertThat(detail.get("available").asText()).isEqualTo("880");
        var list = call("GET", "/api/v1/wallets", null, token, null).getBody().get("items");
        assertThat(list.get(0)).isEqualTo(detail);
        error(call("POST", path(w)+"/close", Map.of("version", 0), token, null), 409, "WALLET_NOT_EMPTY");
        assertThat(count("goal_entries")).isEqualTo(3);
        ledger(id, "EXPENSE", "1330", false); // Deliberately invalid out-of-band fixture, fail closed.
        error(call("POST", path(w)+"/close", Map.of("version", 0), token, null), 500, "INTERNAL_ERROR");
        assertThat(jdbc.queryForObject("SELECT closed_at FROM wallets WHERE id=?", java.sql.Timestamp.class, id)).isNull();
    }

    @Test void readsFailClosedOnOverflowAndNegativeLedgerTotals() {
        var w = created("Overflow", "0");
        ledger(w.get("id").asLong(), "INCOME", "9999999999999999999", false);
        assertThat(call("GET", path(w), null, token, null).getBody().get("balance").asText()).isEqualTo("9999999999999999999");
        ledger(w.get("id").asLong(), "INCOME", "1", false);
        error(call("GET", path(w), null, token, null), 500, "INTERNAL_ERROR");
        var negative = created("Negative", "0");
        ledger(negative.get("id").asLong(), "EXPENSE", "1", false);
        error(call("GET", path(negative), null, token, null), 500, "INTERNAL_ERROR");
    }

    @Test void closeWaitsForWalletLockAndSeesCommittedLedger() throws Exception {
        var w = created("Locked", "0");
        long id = w.get("id").asLong();
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var writer = pool.submit(() -> new TransactionTemplate(manager).execute(status -> {
                jdbc.queryForObject("SELECT id FROM wallets WHERE id=? FOR UPDATE", Long.class, id);
                locked.countDown();
                try { if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test lock timeout"); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
                ledger(id, "INCOME", "10", false);
                return null;
            }));
            assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
            var closing = pool.submit(() -> call("POST", path(w)+"/close", Map.of("version", 0), token, null));
            try {
                assertThatThrownBy(() -> closing.get(250, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            } finally { release.countDown(); }
            writer.get(10, TimeUnit.SECONDS);
            error(closing.get(10, TimeUnit.SECONDS), 409, "WALLET_NOT_EMPTY");
        } finally { release.countDown(); }
        assertThat(call("GET", path(w), null, token, null).getBody().get("balance").asText()).isEqualTo("10");
    }

    private void ledger(long id, String type, String amount, boolean deleted) {
        jdbc.update("INSERT INTO transactions(wallet_id,category_code,type,amount,occurred_on,source,deleted_at) VALUES (?,?,?,?, '2026-01-01','MANUAL',?)",
                id, type.equals("INCOME") ? "SALARY" : "FOOD", type, new java.math.BigDecimal(amount), deleted ? java.sql.Timestamp.from(clock.instant()) : null);
    }
    private List<ResponseEntity<JsonNode>> parallel(Supplier<ResponseEntity<JsonNode>> first, Supplier<ResponseEntity<JsonNode>> second) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return first.get(); });
            var b = pool.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return second.get(); });
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        }
    }
    private String account(String email) {
        // Never write auth request/response samples: no actual credentials or tokens in artifacts.
        var h = new HttpHeaders(); h.setContentType(MediaType.APPLICATION_JSON);
        var registered = http.postForEntity("/api/v1/auth/register", new HttpEntity<>(Map.of("displayName", "Wallet test", "email", email, "password", "TestOnly1234"), h), JsonNode.class);
        assertThat(registered.getStatusCode().value()).isEqualTo(201);
        var login = http.postForEntity("/api/v1/auth/login", new HttpEntity<>(Map.of("email", email, "password", "TestOnly1234"), h), JsonNode.class);
        assertThat(login.getStatusCode().value()).isEqualTo(200);
        return login.getBody().get("accessToken").asText();
    }
    private String key() { return UUID.randomUUID().toString(); }
    private Map<String, String> input(String name, String amount) { return Map.of("name", name, "kind", "REGULAR", "openingBalance", amount); }
    private String path(JsonNode w) { return "/api/v1/wallets/"+w.get("id").asText(); }
    private long count(String table) { return jdbc.queryForObject("SELECT COUNT(*) FROM "+table, Long.class); }
    private ResponseEntity<JsonNode> create(Object input, String key) { return call("POST", "/api/v1/wallets", input, token, key); }
    private JsonNode created(String name, String amount) {
        var r = create(input(name, amount), key());
        assertThat(r.getStatusCode().value()).isEqualTo(201);
        return r.getBody();
    }
    private ResponseEntity<JsonNode> call(String method, String path, Object body, String bearer, String key) {
        var headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        if (bearer != null) headers.setBearerAuth(bearer);
        if (key != null) headers.set("Idempotency-Key", key);
        var result = http.exchange(path, HttpMethod.valueOf(method), new HttpEntity<>(body, headers), JsonNode.class);
        String template = path.split("\\?", 2)[0].replaceFirst("/wallets/[^/]+", "/wallets/{id}");
        // DELETE wallet is denied by security and has no operation in the frozen spec.
        if (!method.equals("DELETE")) {
            Map<String, Object> sample = new LinkedHashMap<>();
            sample.put("method", method.toLowerCase(Locale.ROOT)); sample.put("path", template);
            sample.put("status", result.getStatusCode().value()); sample.put("body", result.getBody());
            SAMPLES.add(sample);
        }
        return result;
    }
    private void error(ResponseEntity<JsonNode> r, int status, String code) {
        assertThat(r.getStatusCode().value()).isEqualTo(status);
        assertThat(r.getBody().get("code").asText()).isEqualTo(code);
        assertThat(r.getBody().get("traceId").asText()).isEqualTo(r.getHeaders().getFirst("X-Trace-Id"));
        assertThat(r.getBody().get("fieldErrors").isArray()).isTrue();
    }
}
