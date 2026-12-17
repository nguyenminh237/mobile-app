package com.rinminh.backend_app.transaction;

import com.fasterxml.jackson.databind.*;
import com.rinminh.backend_app.auth.MutableClock;
import com.rinminh.backend_app.common.idempotency.service.IdempotencyService;
import com.rinminh.backend_app.wallet.service.WalletAccessService;
import java.nio.file.Path;
import java.time.*;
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
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
@Import(TransactionFlowIT.TimeConfig.class)
class TransactionFlowIT {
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
    @Autowired ObjectMapper json;
    @Autowired PlatformTransactionManager manager;
    @SpyBean IdempotencyService idempotency;
    @SpyBean WalletAccessService access;
    private IdempotencyService idempotencyTarget;
    private WalletAccessService accessTarget;
    private String token;
    private long owner;

    @BeforeEach void setup() {
        idempotencyTarget = AopTestUtils.getUltimateTargetObject(idempotency);
        accessTarget = AopTestUtils.getUltimateTargetObject(access);
        reset(idempotencyTarget, accessTarget);
        http.getRestTemplate().setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        // Disposable class-owned container only. No .env or Compose volume is read or modified.
        for (String table : List.of("goal_entries", "savings_goals", "transactions", "transfers", "idempotency_requests", "refresh_tokens", "auth_sessions", "wallets", "users")) {
            jdbc.update("DELETE FROM " + table);
        }
        jdbc.update("UPDATE categories SET active=true");
        clock.advance(Duration.ofDays(10));
        token = account("owner@example.test");
        owner = jdbc.queryForObject("SELECT id FROM users WHERE email='owner@example.test'", Long.class);
    }

    @AfterAll static void evidence() throws Exception {
        new ObjectMapper().writeValue(Path.of("target/t06-http-examples.json").toFile(), Map.of(
                "contractVersion", "1.1.0", "tokensRedacted", true,
                "source", "TransactionFlowIT real HTTP on isolated MySQL 8.0.36", "samples", SAMPLES));
    }

    @Test void expenseLifecyclePreservesAllocationAndChangesBalanceExactlyOnce() {
        var w = wallet("300000", true);
        allocate(w, "100000");
        var tx = created(input(w, "EXPENSE", "50000"));
        money(w, "250000", "100000", "150000");
        assertThat(tx.get("amount").isTextual()).isTrue();
        assertThat(tx.get("walletId").isTextual()).isTrue();
        assertThat(tx.get("categoryLabel").asText()).isEqualTo("Ăn uống");
        assertThat(tx.get("walletName")).isEqualTo(w.get("name"));
        assertThat(tx.get("note").isNull()).isTrue();
        assertThat(tx.get("source").asText()).isEqualTo("MANUAL");
        assertThat(get(path(tx)).getBody()).isEqualTo(tx);
        var edit = updateBody(tx); edit.put("amount", "80000"); edit.put("note", "Bữa trưa");
        var updated = call("PATCH", path(tx), edit, token, null);
        assertThat(updated.getStatusCode().value()).isEqualTo(200);
        assertThat(updated.getBody().get("version").asLong()).isEqualTo(1);
        money(w, "220000", "100000", "120000");
        var deleted = call("DELETE", path(tx)+"?version=1", null, token, null);
        assertThat(deleted.getStatusCode().value()).isEqualTo(204);
        assertThat(deleted.getBody()).isNull();
        money(w, "300000", "100000", "200000");
        error(get(path(tx)), 404, "RESOURCE_NOT_FOUND");
        error(call("DELETE", path(tx)+"?version=1", null, token, null), 404, "RESOURCE_NOT_FOUND");
        assertThat(get("/api/v1/transactions").getBody().get("items").size()).isZero();
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM transactions WHERE id=?", Boolean.class, tx.get("id").asLong())).isTrue();
        assertThat(jdbc.queryForObject("SELECT version FROM transactions WHERE id=?", Long.class, tx.get("id").asLong())).isEqualTo(2);
    }

    @Test void deletingOrReducingIncomeThatHasBeenSpentRollsBack() {
        var w = wallet("0", false);
        var income = created(input(w, "INCOME", "100000"));
        var expense = created(input(w, "EXPENSE", "80000"));
        error(call("DELETE", path(income)+"?version=0", null, token, null), 409, "INSUFFICIENT_AVAILABLE_BALANCE");
        var edit = updateBody(income); edit.put("amount", "50000");
        error(call("PATCH", path(income), edit, token, null), 409, "INSUFFICIENT_AVAILABLE_BALANCE");
        money(w, "20000", "0", "20000");
        assertThat(get(path(income)).getBody()).isEqualTo(income);
        assertThat(call("DELETE", path(expense)+"?version=0", null, token, null).getStatusCode().value()).isEqualTo(204);
        assertThat(call("DELETE", path(income)+"?version=0", null, token, null).getStatusCode().value()).isEqualTo(204);
        money(w, "0", "0", "0");
    }

    @Test void incomeBackedByAllocationCannotBeRemovedOrMovedAway() {
        var w = wallet("0", true);
        var other = wallet("0", true);
        var income = created(input(w, "INCOME", "100000"));
        allocate(w, "80000");
        error(call("DELETE", path(income)+"?version=0", null, token, null), 409, "INSUFFICIENT_AVAILABLE_BALANCE");
        var edit = updateBody(income); edit.put("walletId", other.get("id").asText());
        error(call("PATCH", path(income), edit, token, null), 409, "INSUFFICIENT_AVAILABLE_BALANCE");
        money(w, "100000", "80000", "20000"); money(other, "0", "0", "0");
        assertThat(get(path(income)).getBody()).isEqualTo(income);
    }

    @Test void movingExpenseChecksBothWalletsAndCanChangeTypeAtomically() {
        var a = wallet("300000", false); var b = wallet("100000", false);
        var tx = created(input(a, "EXPENSE", "50000"));
        var edit = updateBody(tx); edit.put("walletId", b.get("id").asText());
        var moved = call("PATCH", path(tx), edit, token, null);
        assertThat(moved.getStatusCode().value()).isEqualTo(200);
        money(a, "300000", "0", "300000"); money(b, "50000", "0", "50000");
        var tooLarge = updateBody(moved.getBody()); tooLarge.put("amount", "100001");
        error(call("PATCH", path(tx), tooLarge, token, null), 409, "INSUFFICIENT_AVAILABLE_BALANCE");
        assertThat(get(path(tx)).getBody()).isEqualTo(moved.getBody());
        var income = updateBody(moved.getBody()); income.put("type", "INCOME"); income.put("categoryCode", "SALARY");
        assertThat(call("PATCH", path(tx), income, token, null).getStatusCode().value()).isEqualTo(200);
        money(b, "150000", "0", "150000");
    }

    @Test void ownershipCoversCreateReadListUpdateDeleteAndTargetWallet() {
        var w = wallet("100000", false); var tx = created(input(w, "EXPENSE", "1"));
        String other = account("other@example.test");
        error(call("POST", "/api/v1/transactions", input(w, "INCOME", "1"), other, key()), 404, "RESOURCE_NOT_FOUND");
        error(call("GET", path(tx), null, other, null), 404, "RESOURCE_NOT_FOUND");
        error(call("GET", "/api/v1/transactions?walletId="+w.get("id").asText(), null, other, null), 404, "RESOURCE_NOT_FOUND");
        error(call("PATCH", path(tx), updateBody(tx), other, null), 404, "RESOURCE_NOT_FOUND");
        error(call("DELETE", path(tx)+"?version=0", null, other, null), 404, "RESOURCE_NOT_FOUND");
        assertThat(call("GET", "/api/v1/transactions", null, other, null).getBody().get("totalElements").asText()).isEqualTo("0");
        var foreign = call("POST", "/api/v1/wallets", Map.of("name", "Foreign", "kind", "REGULAR", "openingBalance", "1000"), other, key()).getBody();
        var edit = updateBody(tx); edit.put("walletId", foreign.get("id").asText());
        error(call("PATCH", path(tx), edit, token, null), 404, "RESOURCE_NOT_FOUND");
        error(get("/api/v1/transactions/9223372036854775807"), 404, "RESOURCE_NOT_FOUND");
        assertThat(get(path(tx)).getBody()).isEqualTo(tx);
    }

    @Test void allOperationsRequireAuthenticationAndTaskEightRemainsDenied() {
        var w = wallet("1", false); var tx = created(input(w, "INCOME", "1"));
        error(call("GET", "/api/v1/transactions", null, null, null), 401, "INVALID_TOKEN");
        error(call("GET", path(tx), null, null, null), 401, "INVALID_TOKEN");
        error(call("POST", "/api/v1/transactions", input(w, "INCOME", "1"), null, key()), 401, "INVALID_TOKEN");
        error(call("PATCH", path(tx), updateBody(tx), null, null), 401, "INVALID_TOKEN");
        error(call("DELETE", path(tx)+"?version=0", null, null, null), 401, "INVALID_TOKEN");
        error(call("POST", "/api/v1/voice/parse", null, token, null), 415, "UNSUPPORTED_AUDIO_FORMAT");
    }

    @Test void strictInputMoneyIdsEnumsUnknownAndDuplicateFieldsAreRejected() throws Exception {
        var w = wallet("100000", false);
        for (Object amount : List.of("0", "-1", "01", "1.1", "1,000", " 1", "1000000000000000", 100, true)) {
            var body = input(w, "EXPENSE", "1"); body.put("amount", amount);
            error(create(body, key()), 400, "INVALID_REQUEST");
        }
        for (Object id : List.of("0", "01", "-1", "9223372036854775808", 1, true)) {
            var body = input(w, "INCOME", "1"); body.put("walletId", id);
            error(create(body, key()), 400, "INVALID_REQUEST");
        }
        for (Object type : List.of("UNKNOWN", "TRANSFER", "income", 0)) {
            var body = input(w, "INCOME", "1"); body.put("type", type);
            error(create(body, key()), 400, "INVALID_REQUEST");
        }
        for (String field : List.of("userId", "balance", "version", "id", "deletedAt")) {
            var body = input(w, "INCOME", "1"); body.put(field, "1");
            error(create(body, key()), 400, "INVALID_REQUEST");
        }
        var invalidSource = input(w, "INCOME", "1"); invalidSource.put("source", "AI");
        error(create(invalidSource, key()), 400, "INVALID_REQUEST");
        var missing = input(w, "INCOME", "1"); missing.remove("source");
        error(create(missing, key()), 400, "INVALID_REQUEST");
        String raw = json.writeValueAsString(input(w, "INCOME", "1"));
        error(create(raw.substring(0, raw.length()-1)+",\"amount\":\"2\"}", key()), 400, "INVALID_REQUEST");
        error(create(input(w, "INCOME", "1"), null), 400, "INVALID_REQUEST");
        error(create(input(w, "INCOME", "1"), "not-uuid"), 400, "INVALID_REQUEST");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transactions", Long.class)).isZero();
    }

    @Test void categoryMustBeActiveAndMatchTypeButHistoryStillReadsInactiveLabels() {
        var w = wallet("1000", false);
        var missing = input(w, "INCOME", "1"); missing.put("categoryCode", "MISSING");
        error(create(missing, key()), 422, "INVALID_CATEGORY");
        var wrong = input(w, "INCOME", "1"); wrong.put("categoryCode", "FOOD");
        error(create(wrong, key()), 422, "CATEGORY_TYPE_MISMATCH");
        var tx = created(input(w, "EXPENSE", "1"));
        jdbc.update("UPDATE categories SET active=false WHERE code='FOOD'");
        error(create(input(w, "EXPENSE", "1"), key()), 422, "INVALID_CATEGORY");
        assertThat(get(path(tx)).getBody().get("categoryLabel").asText()).isEqualTo("Ăn uống");
        assertThat(get("/api/v1/transactions?categoryCode=FOOD").getBody().get("items").size()).isEqualTo(1);
        assertThat(get("/api/v1/categories?type=EXPENSE").getBody().findValuesAsText("code")).doesNotContain("FOOD");
        assertThat(get("/api/v1/categories?type=EXPENSE&includeInactive=true").getBody().findValuesAsText("code"))
                .contains("FOOD").doesNotContain("SALARY");
        error(get("/api/v1/categories?includeInactive=1"), 400, "INVALID_REQUEST");
    }

    @Test void datesUseVietnamTodayStrictCalendarFormatAndMinimumYear() {
        // UTC 17:30 is already tomorrow in Vietnam. Re-login after advancing beyond old token TTL.
        Instant nextBoundary = clock.instant().atZone(ZoneOffset.UTC).toLocalDate().plusDays(1).atTime(17,30).toInstant(ZoneOffset.UTC);
        clock.advance(Duration.between(clock.instant(), nextBoundary));
        token = login("owner@example.test");
        var w = wallet("0", false);
        String localToday = LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh"))).toString();
        var today = input(w, "INCOME", "1"); today.put("occurredOn", localToday);
        assertThat(create(today, key()).getStatusCode().value()).isEqualTo(201);
        today.put("occurredOn", LocalDate.parse(localToday).plusDays(1).toString());
        error(create(today, key()), 422, "FUTURE_TRANSACTION_DATE");
        today.put("occurredOn", "1900-01-01"); assertThat(create(today, key()).getStatusCode().value()).isEqualTo(201);
        today.put("occurredOn", "1899-12-31"); error(create(today, key()), 400, "INVALID_REQUEST");
        for (Object date : List.of("2026-02-29", "2026-11-31", "2026-1-01", "01/01/2026", "2026-01-01T00:00:00Z", "0000-01-01")) {
            today.put("occurredOn", date); error(create(today, key()), 400, "INVALID_DATE_FORMAT");
        }
        today.put("occurredOn", "2024-02-29"); assertThat(create(today, key()).getStatusCode().value()).isEqualTo(201);
    }

    @Test void nullableNoteRequiredForPatchAndSourceIsImmutable() {
        var w = wallet("0", false); var body = input(w, "INCOME", "1");
        body.put("source", "VOICE"); body.put("note", "😀".repeat(255));
        var tx = created(body);
        var tooLong = input(w, "INCOME", "1"); tooLong.put("note", "😀".repeat(256));
        error(create(tooLong, key()), 400, "INVALID_REQUEST");
        var edit = updateBody(tx); edit.remove("note");
        error(call("PATCH", path(tx), edit, token, null), 400, "INVALID_REQUEST");
        edit.put("note", null);
        var updated = call("PATCH", path(tx), edit, token, null);
        assertThat(updated.getStatusCode().value()).isEqualTo(200);
        assertThat(updated.getBody().get("note").isNull()).isTrue();
        assertThat(updated.getBody().get("source").asText()).isEqualTo("VOICE");
        var extra = updateBody(updated.getBody()); extra.put("source", "MANUAL");
        error(call("PATCH", path(tx), extra, token, null), 400, "INVALID_REQUEST");
        for (Object version : List.of("1", 1.5, -1, true)) {
            var bad = updateBody(updated.getBody()); bad.put("version", version);
            error(call("PATCH", path(tx), bad, token, null), 400, "INVALID_REQUEST");
        }
    }

    @Test void paginationFiltersSortAndEmptyPagesHaveStableContract() {
        var a = wallet("100", false); var b = wallet("100", false);
        var first = input(a, "INCOME", "1"); first.put("occurredOn", "2026-11-01"); var old = created(first);
        var second = input(a, "EXPENSE", "2"); second.put("occurredOn", "2026-11-02"); var sameDayLow = created(second);
        var third = input(b, "INCOME", "3"); third.put("occurredOn", "2026-11-02"); var sameDayHigh = created(third);
        var page = get("/api/v1/transactions?size=2").getBody();
        assertThat(page.get("page").asInt()).isZero(); assertThat(page.get("size").asInt()).isEqualTo(2);
        assertThat(page.get("totalElements").asText()).isEqualTo("3"); assertThat(page.get("totalPages").asInt()).isEqualTo(2);
        assertThat(page.get("items").get(0)).isEqualTo(sameDayHigh); assertThat(page.get("items").get(1)).isEqualTo(sameDayLow);
        assertThat(get("/api/v1/transactions?page=1&size=2").getBody().get("items").get(0)).isEqualTo(old);
        assertThat(get("/api/v1/transactions?page=99").getBody().get("items").size()).isZero();
        assertThat(get("/api/v1/transactions?from=2026-11-02&to=2026-11-02").getBody().get("totalElements").asText()).isEqualTo("2");
        assertThat(get("/api/v1/transactions?walletId="+a.get("id").asText()+"&type=EXPENSE&categoryCode=FOOD&from=2026-11-02&to=2026-11-02").getBody().get("items").get(0)).isEqualTo(sameDayLow);
        assertThat(get("/api/v1/transactions?categoryCode=UNKNOWN").getBody().get("totalPages").asInt()).isZero();
        assertThat(get("/api/v1/transactions?from=2026-12-01").getBody().get("items").size()).isZero();
        assertThat(get("/api/v1/transactions?to=2026-11-01").getBody().get("items").size()).isEqualTo(1);
        call("DELETE", path(sameDayHigh)+"?version=0", null, token, null);
        assertThat(get("/api/v1/transactions").getBody().get("totalElements").asText()).isEqualTo("2");
    }

    @Test void queryPathDeleteBodyAndVersionAreStrict() {
        for (String query : List.of("page=-1", "page=2147483648", "page=1.5", "size=0", "size=101", "size=true", "sort=amount", "page=0&page=1", "walletId=0", "type=TRANSFER", "categoryCode=", "from=2026-02-30", "from=2026-11-02&to=2026-11-01")) {
            assertThat(get("/api/v1/transactions?"+query).getStatusCode().value()).isEqualTo(400);
        }
        for (String id : List.of("0", "01", "-1", "abc", "9223372036854775808")) error(get("/api/v1/transactions/"+id), 400, "INVALID_REQUEST");
        var w = wallet("0", false); var tx = created(input(w, "INCOME", "1"));
        for (String query : List.of("", "?version=-1", "?version=0&version=0", "?version=0.0", "?version=9223372036854775808", "?version=0&userId=1")) {
            error(call("DELETE", path(tx)+query, null, token, null), 400, "INVALID_REQUEST");
        }
        error(call("DELETE", path(tx)+"?version=0", Map.of("version", 0), token, null), 400, "INVALID_REQUEST");
        error(call("DELETE", path(tx)+"?version=0", "null", token, null), 400, "INVALID_REQUEST");
        error(get(path(tx)+"?other=1"), 400, "INVALID_REQUEST");
        error(call("POST", "/api/v1/transactions?other=1", input(w, "INCOME", "1"), token, key()), 400, "INVALID_REQUEST");
    }

    @Test void noteSearchFoldsVietnameseAccentsBeforePaginationAndKeepsHistoryScope() {
        var historical = wallet("7", false);
        var otherWallet = wallet("10", false);
        var first = input(historical, "EXPENSE", "3");
        first.put("note", "Cà phê, tiền điện 10%_");
        first.put("occurredOn", "2026-11-01");
        var older = created(first);
        var second = input(historical, "EXPENSE", "4");
        second.put("note", "CÀ PHÊ sáng");
        second.put("occurredOn", "2026-11-02");
        var newer = created(second);
        var unrelated = input(otherWallet, "EXPENSE", "1");
        unrelated.put("note", "cà phê ở ví khác");
        created(unrelated);
        var removedInput = input(otherWallet, "EXPENSE", "1");
        removedInput.put("note", "cà phê chỉ có trong bản ghi đã xóa");
        var removed = created(removedInput);
        assertThat(call("DELETE", path(removed) + "?version=0", null, token, null).getStatusCode().value()).isEqualTo(204);
        assertThat(call("POST", "/api/v1/wallets/" + historical.get("id").asText() + "/close", Map.of("version", 0), token, null)
                .getStatusCode().value()).isEqualTo(200);
        jdbc.update("UPDATE categories SET active=false WHERE code='FOOD'");

        String path = "/api/v1/transactions?walletId=" + historical.get("id").asText()
                + "&type=EXPENSE&categoryCode=FOOD&from=2026-11-01&to=2026-11-30";
        var page = getEncoded(path + "&q=CA%20PHE&size=1");
        assertThat(page.get("totalElements").asText()).isEqualTo("2");
        assertThat(page.get("items").get(0)).isEqualTo(newer);
        assertThat(getEncoded(path + "&q=ca%20phe&page=1&size=1").at("/items/0")).isEqualTo(older);
        assertThat(get(path + "&q=dien").getBody().get("items").get(0)).isEqualTo(older);
        var literal = get(path + "&q=_").getBody();
        assertThat(literal.get("totalElements").asText()).isEqualTo("1");
        assertThat(literal.get("items").get(0)).isEqualTo(older);
        assertThat(getEncoded(path + "&q=%25").get("totalElements").asText()).isEqualTo("1");
        assertThat(getEncoded("/api/v1/transactions?q=ca%20phe").get("totalElements").asText()).isEqualTo("3");
        error(get(path + "&q=one&q=two"), 400, "INVALID_REQUEST");
        error(get(path + "&q=" + "a".repeat(256)), 400, "INVALID_REQUEST");
    }

    @Test void closedWalletHistoryIsReadableButNoFinancialMutationIsAllowed() {
        var w = wallet("10", false); var tx = created(input(w, "EXPENSE", "10"));
        assertThat(call("POST", "/api/v1/wallets/"+w.get("id").asText()+"/close", Map.of("version", 0), token, null).getStatusCode().value()).isEqualTo(200);
        assertThat(get(path(tx)).getStatusCode().value()).isEqualTo(200);
        assertThat(get("/api/v1/transactions?walletId="+w.get("id").asText()).getBody().get("items").size()).isEqualTo(1);
        error(create(input(w, "INCOME", "1"), key()), 409, "CONCURRENT_MODIFICATION");
        var edit = updateBody(tx); edit.put("amount", "5");
        error(call("PATCH", path(tx), edit, token, null), 409, "CONCURRENT_MODIFICATION");
        error(call("DELETE", path(tx)+"?version=0", null, token, null), 409, "CONCURRENT_MODIFICATION");
    }

    @Test void retryReplaysOriginalSnapshotAfterEditDeleteAndClose() {
        var w = wallet("0", false); String key = key(); var body = input(w, "INCOME", "10");
        var original = create(body, key).getBody();
        var reordered = new LinkedHashMap<String,Object>();
        reordered.put("note", null); body.forEach(reordered::put);
        assertThat(create(reordered, key.toUpperCase(Locale.ROOT)).getBody()).isEqualTo(original);
        var edit = updateBody(original); edit.put("note", "Edited");
        assertThat(call("PATCH", path(original), edit, token, null).getStatusCode().value()).isEqualTo(200);
        assertThat(call("DELETE", path(original)+"?version=1", null, token, null).getStatusCode().value()).isEqualTo(204);
        call("POST", "/api/v1/wallets/"+w.get("id").asText()+"/close", Map.of("version", 0), token, null);
        var replay = create(body, key);
        assertThat(replay.getStatusCode().value()).isEqualTo(201); assertThat(replay.getBody()).isEqualTo(original);
        body.put("amount", "11"); error(create(body, key), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transactions", Long.class)).isEqualTo(1);
    }

    @Test void keyScopeIncludesOwnerAndOperationPath() {
        String shared = key(); var w = wallet("0", false);
        created(input(w, "INCOME", "1"));
        var transaction = create(input(w, "INCOME", "1"), shared);
        assertThat(transaction.getStatusCode().value()).isEqualTo(201);
        error(call("POST", "/api/v1/wallets", Map.of("name", "Wrong reuse", "kind", "REGULAR", "openingBalance", "0"), token, shared), 409, "IDEMPOTENCY_KEY_REUSED");
        String other = account("other@example.test");
        var foreign = call("POST", "/api/v1/wallets", Map.of("name", "Other", "kind", "REGULAR", "openingBalance", "0"), other, key()).getBody();
        assertThat(call("POST", "/api/v1/transactions", input(foreign, "INCOME", "1"), other, shared).getStatusCode().value()).isEqualTo(201);
    }

    @Test void concurrentIdenticalCreatesCommitOneTransactionAndReplayBoth() throws Exception {
        var w = wallet("100000", false); String key = key(); var body = input(w, "EXPENSE", "1000");
        var pair = parallel(() -> create(body, key), () -> create(body, key));
        assertThat(pair).allSatisfy(r -> assertThat(r.getStatusCode().value()).isEqualTo(201));
        assertThat(pair.get(0).getBody()).isEqualTo(pair.get(1).getBody());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transactions", Long.class)).isEqualTo(1);
        money(w, "99000", "0", "99000");
    }

    @Test void concurrentExpensesCannotSpendTheSameAvailableMoney() throws Exception {
        var w = wallet("300000", true); allocate(w, "100000");
        var pair = parallel(() -> create(input(w, "EXPENSE", "150000"), key()), () -> create(input(w, "EXPENSE", "150000"), key()));
        assertThat(pair.stream().map(r -> r.getStatusCode().value())).containsExactlyInAnyOrder(201, 409);
        error(pair.stream().filter(r -> r.getStatusCode().value()==409).findFirst().orElseThrow(), 409, "INSUFFICIENT_AVAILABLE_BALANCE");
        money(w, "150000", "100000", "50000");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transactions", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_requests WHERE response_status IS NULL", Long.class)).isZero();
    }

    @Test void concurrentDifferentPayloadSameKeyHasOneSuccessAndOneConflict() throws Exception {
        var w = wallet("0", false); String key = key();
        var pair = parallel(() -> create(input(w, "INCOME", "10"), key), () -> create(input(w, "INCOME", "20"), key));
        assertThat(pair.stream().map(r -> r.getStatusCode().value())).containsExactlyInAnyOrder(201, 409);
        error(pair.stream().filter(r -> r.getStatusCode().value()==409).findFirst().orElseThrow(), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transactions", Long.class)).isEqualTo(1);
    }

    @Test void concurrentSameVersionEditsAndDeleteDoNotOverwrite() throws Exception {
        var w = wallet("100", false); var tx = created(input(w, "EXPENSE", "10"));
        var a = updateBody(tx); a.put("amount", "20"); var b = updateBody(tx); b.put("amount", "30");
        var pair = parallel(() -> call("PATCH", path(tx), a, token, null), () -> call("PATCH", path(tx), b, token, null));
        assertThat(pair.stream().map(r -> r.getStatusCode().value())).containsExactlyInAnyOrder(200, 409);
        error(pair.stream().filter(r -> r.getStatusCode().value()==409).findFirst().orElseThrow(), 409, "STALE_RESOURCE");
        error(call("DELETE", path(tx)+"?version=0", null, token, null), 409, "STALE_RESOURCE");
        assertThat(get(path(tx)).getBody().get("version").asLong()).isEqualTo(1);
    }

    @Test void closingAndDeletingAnExpenseCannotCreateMoneyInsideAClosedWallet() throws Exception {
        var w = wallet("10", false); var tx = created(input(w, "EXPENSE", "10"));
        var pair = parallel(() -> call("DELETE", path(tx)+"?version=0", null, token, null),
                () -> call("POST", "/api/v1/wallets/"+w.get("id").asText()+"/close", Map.of("version", 0), token, null));
        int deleted = pair.get(0).getStatusCode().value(), closed = pair.get(1).getStatusCode().value();
        assertThat((deleted==204 && closed==409) || (deleted==409 && closed==200)).isTrue();
        var current = get("/api/v1/wallets/"+w.get("id").asText()).getBody();
        if (closed==200) {
            assertThat(current.get("closedAt").isNull()).isFalse();
            money(w, "0", "0", "0");
        } else {
            assertThat(current.get("closedAt").isNull()).isTrue();
            money(w, "10", "0", "10");
        }
    }

    @Test void concurrentIncomeDeletionAndExpenseNeverLeaveNegativeAvailableBalance() throws Exception {
        var w = wallet("0", false); var income = created(input(w, "INCOME", "200"));
        var pair = parallel(() -> call("DELETE", path(income)+"?version=0", null, token, null),
                () -> create(input(w, "EXPENSE", "150"), key()));
        int removed = pair.get(0).getStatusCode().value(), expense = pair.get(1).getStatusCode().value();
        assertThat((removed==204 && expense==409) || (removed==409 && expense==201)).isTrue();
        money(w, expense==201 ? "50" : "0", "0", expense==201 ? "50" : "0");
    }

    @Test void oppositeWalletMovesAcquireLocksInConsistentOrder() throws Exception {
        var a = wallet("100000", false); var b = wallet("100000", false);
        var ta = created(input(a, "EXPENSE", "10000")); var tb = created(input(b, "EXPENSE", "20000"));
        var ea = updateBody(ta); ea.put("walletId", b.get("id").asText());
        var eb = updateBody(tb); eb.put("walletId", a.get("id").asText());
        var pair = parallel(() -> call("PATCH", path(ta), ea, token, null), () -> call("PATCH", path(tb), eb, token, null));
        assertThat(pair).allSatisfy(r -> assertThat(r.getStatusCode().value()).isEqualTo(200));
        money(a, "80000", "0", "80000"); money(b, "90000", "0", "90000");
    }

    @Test void rechecksWalletPointerAfterWaitingRatherThanLockingNewWalletOutOfOrder() throws Exception {
        var a = wallet("100", false); var b = wallet("100", false); var tx = created(input(a, "EXPENSE", "1"));
        var entered = new CountDownLatch(1); var permitCommit = new CountDownLatch(1); var locked = new CountDownLatch(1);
        doAnswer(invocation -> { entered.countDown(); return invocation.callRealMethod(); }).when(accessTarget).lockActiveOwned(eq(owner), anyCollection());
        try (var pool = Executors.newFixedThreadPool(2)) {
            var mover = pool.submit(() -> new TransactionTemplate(manager).execute(status -> {
                for (long id : List.of(a.get("id").asLong(), b.get("id").asLong())) jdbc.queryForObject("SELECT id FROM wallets WHERE id=? FOR UPDATE", Long.class, id);
                locked.countDown();
                try { if (!permitCommit.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test timeout"); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
                jdbc.update("UPDATE transactions SET wallet_id=?,version=version+1 WHERE id=?", b.get("id").asLong(), tx.get("id").asLong());
                return null;
            }));
            assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
            var edit = updateBody(tx);
            var update = pool.submit(() -> call("PATCH", path(tx), edit, token, null));
            try { assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue(); }
            finally { permitCommit.countDown(); }
            mover.get(10, TimeUnit.SECONDS);
            error(update.get(10, TimeUnit.SECONDS), 409, "STALE_RESOURCE");
        } finally { permitCommit.countDown(); }
        assertThat(get(path(tx)).getBody().get("walletId")).isEqualTo(b.get("id"));
    }

    @Test void failureAfterInsertRollsBackLedgerAndKeyThenSameKeyCanRetry() {
        var w = wallet("100", false); String key = key();
        doThrow(new IllegalStateException("Injected after transaction insert")).when(idempotencyTarget).complete(any(), eq(201), any());
        error(create(input(w, "EXPENSE", "10"), key), 500, "INTERNAL_ERROR");
        money(w, "100", "0", "100");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transactions", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_requests WHERE request_key=?", Long.class, key)).isZero();
        reset(idempotencyTarget);
        assertThat(create(input(w, "EXPENSE", "10"), key).getStatusCode().value()).isEqualTo(201);
        money(w, "90", "0", "90");
    }

    @Test void insufficientBalanceDoesNotConsumeKeyAndOverflowIsRejectedBeforeInsert() {
        var w = wallet("0", false); String retry = key();
        error(create(input(w, "EXPENSE", "10"), retry), 409, "INSUFFICIENT_AVAILABLE_BALANCE");
        created(input(w, "INCOME", "10"));
        assertThat(create(input(w, "EXPENSE", "10"), retry).getStatusCode().value()).isEqualTo(201);
        var large = wallet("0", false);
        jdbc.update("INSERT INTO transactions(wallet_id,category_code,type,amount,occurred_on,source) VALUES (?,'SALARY','INCOME',9999999999999999998,'2026-01-01','MANUAL')", large.get("id").asLong());
        assertThat(create(input(large, "INCOME", "1"), key()).getStatusCode().value()).isEqualTo(201);
        money(large, "9999999999999999999", "0", "9999999999999999999");
        String key = key(); error(create(input(large, "INCOME", "1"), key), 409, "CONCURRENT_MODIFICATION");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_requests WHERE request_key=?", Long.class, key)).isZero();
    }

    private void allocate(JsonNode w, String amount) {
        jdbc.update("INSERT INTO savings_goals(user_id,wallet_id,name,target_amount,deadline) VALUES (?,?,'Fixture',999999999,'2090-01-01')", owner, w.get("id").asLong());
        long goal = jdbc.queryForObject("SELECT MAX(id) FROM savings_goals WHERE wallet_id=?", Long.class, w.get("id").asLong());
        jdbc.update("INSERT INTO goal_entries(goal_id,type,amount) VALUES (?,'ALLOCATE',?)", goal, new java.math.BigDecimal(amount));
    }
    private JsonNode wallet(String opening, boolean savings) {
        var result = call("POST", "/api/v1/wallets", Map.of("name", "Wallet "+key(), "kind", savings?"SAVINGS":"REGULAR", "openingBalance", opening), token, key());
        assertThat(result.getStatusCode().value()).isEqualTo(201); return result.getBody();
    }
    private void money(JsonNode w, String balance, String allocated, String available) {
        var result = get("/api/v1/wallets/"+w.get("id").asText());
        assertThat(result.getStatusCode().value()).isEqualTo(200);
        assertThat(result.getBody().get("balance").asText()).isEqualTo(balance);
        assertThat(result.getBody().get("allocated").asText()).isEqualTo(allocated);
        assertThat(result.getBody().get("available").asText()).isEqualTo(available);
    }
    private Map<String,Object> input(JsonNode w, String type, String amount) {
        var body = new LinkedHashMap<String,Object>();
        body.put("walletId", w.get("id").asText()); body.put("type", type); body.put("amount", amount);
        body.put("categoryCode", type.equals("INCOME")?"SALARY":"FOOD"); body.put("occurredOn", "2026-11-15"); body.put("source", "MANUAL");
        return body;
    }
    private Map<String,Object> updateBody(JsonNode tx) {
        var body = new LinkedHashMap<String,Object>();
        for (String field : List.of("walletId", "type", "amount", "categoryCode", "occurredOn")) body.put(field, tx.get(field).asText());
        body.put("note", tx.get("note").isNull()?null:tx.get("note").asText()); body.put("version", tx.get("version").asLong());
        return body;
    }
    private JsonNode created(Object input) { var r = create(input, key()); assertThat(r.getStatusCode().value()).isEqualTo(201); return r.getBody(); }
    private ResponseEntity<JsonNode> create(Object input, String key) { return call("POST", "/api/v1/transactions", input, token, key); }
    private ResponseEntity<JsonNode> get(String path) { return call("GET", path, null, token, null); }
    private JsonNode getEncoded(String path) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        var response = http.exchange(java.net.URI.create(http.getRootUri() + path), HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return response.getBody();
    }
    private String path(JsonNode tx) { return "/api/v1/transactions/"+tx.get("id").asText(); }
    private String key() { return UUID.randomUUID().toString(); }
    private String account(String email) {
        var headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        assertThat(http.postForEntity("/api/v1/auth/register", new HttpEntity<>(Map.of("displayName", "Transaction test", "email", email, "password", "TestOnly1234"), headers), JsonNode.class).getStatusCode().value()).isEqualTo(201);
        return login(email);
    }
    private String login(String email) {
        var headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        var result = http.postForEntity("/api/v1/auth/login", new HttpEntity<>(Map.of("email", email, "password", "TestOnly1234"), headers), JsonNode.class);
        assertThat(result.getStatusCode().value()).isEqualTo(200); return result.getBody().get("accessToken").asText();
    }
    private ResponseEntity<JsonNode> call(String method, String path, Object body, String bearer, String key) {
        var headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        if (bearer != null) headers.setBearerAuth(bearer);
        if (key != null) headers.set("Idempotency-Key", key);
        var result = http.exchange(path, HttpMethod.valueOf(method), new HttpEntity<>(body, headers), JsonNode.class);
        Map<String,Object> sample = new LinkedHashMap<>();
        sample.put("method", method.toLowerCase(Locale.ROOT));
        sample.put("path", path.split("\\?", 2)[0].replaceFirst("/(transactions|wallets)/[^/]+", "/$1/{id}"));
        sample.put("status", result.getStatusCode().value()); sample.put("body", result.getBody());
        SAMPLES.add(sample); return result;
    }
    private void error(ResponseEntity<JsonNode> result, int status, String code) {
        assertThat(result.getStatusCode().value()).isEqualTo(status);
        assertThat(result.getBody().get("code").asText()).isEqualTo(code);
        assertThat(result.getBody().get("traceId").asText()).isEqualTo(result.getHeaders().getFirst("X-Trace-Id"));
        assertThat(result.getBody().get("fieldErrors").isArray()).isTrue();
    }
    private List<ResponseEntity<JsonNode>> parallel(Supplier<ResponseEntity<JsonNode>> first, Supplier<ResponseEntity<JsonNode>> second) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return first.get(); });
            var b = pool.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return second.get(); });
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        }
    }
}
