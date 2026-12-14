package com.rinminh.backend_app.transfer;

import com.fasterxml.jackson.databind.*;
import com.rinminh.backend_app.auth.MutableClock;
import com.rinminh.backend_app.common.idempotency.service.IdempotencyService;
import java.math.BigInteger;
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
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
@Import(TransferActivityIT.TimeConfig.class)
class TransferActivityIT {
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
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @SpyBean IdempotencyService idempotency;
    private IdempotencyService idempotencyTarget;
    private String token;
    private long owner;

    @BeforeEach void setup() {
        idempotencyTarget = AopTestUtils.getUltimateTargetObject(idempotency);
        reset(idempotencyTarget);
        http.getRestTemplate().setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        // Disposable MySQL only: no .env/Compose/DBdev connection.
        for (String table : List.of("goal_entries", "savings_goals", "transactions", "transfers", "idempotency_requests", "refresh_tokens", "auth_sessions", "wallets", "users")) {
            jdbc.update("DELETE FROM " + table);
        }
        jdbc.update("UPDATE categories SET active=true");
        clock.advance(Duration.ofDays(10));
        token = account("owner@example.test");
        owner = jdbc.queryForObject("SELECT id FROM users WHERE email='owner@example.test'", Long.class);
    }

    @AfterAll static void evidence() throws Exception {
        new ObjectMapper().writeValue(Path.of("target/t07-http-examples.json").toFile(), Map.of(
                "contractVersion", "1.1.0", "tokensRedacted", true,
                "source", "TransferActivityIT real HTTP on isolated MySQL 8.0.36", "samples", SAMPLES));
    }

    @Test void transferConservesOneMillionAndNeverCreatesIncomeExpenseRows() {
        var bidv = wallet("300000", false); var mb = wallet("500000", false); var cash = wallet("200000", false);
        var transfer = created(input(mb, bidv, "100000"));
        assertThat(transfer.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "sourceWalletId", "destinationWalletId", "amount", "occurredOn", "note", "createdAt");
        assertThat(transfer.get("id").isTextual()).isTrue(); assertThat(transfer.get("amount").asText()).isEqualTo("100000");
        assertThat(transfer.get("createdAt").asText()).endsWith("Z"); assertThat(transfer.get("note").isNull()).isTrue();
        money(mb, "400000", "0", "400000"); money(bidv, "400000", "0", "400000"); money(cash, "200000", "0", "200000");
        BigInteger sum = BigInteger.ZERO;
        for (var w : get("/api/v1/wallets").getBody().get("items")) sum = sum.add(new BigInteger(w.get("balance").asText()));
        assertThat(sum).isEqualTo(new BigInteger("1000000"));
        assertThat(count("transactions")).isZero();
        assertThat(get("/api/v1/transactions").getBody().get("totalElements").asText()).isEqualTo("0");
        assertThat(get("/api/v1/activities?kind=INCOME").getBody().get("items").size()).isZero();
        assertThat(get("/api/v1/activities?kind=EXPENSE").getBody().get("items").size()).isZero();
    }

    @Test void transferUsesOnlyAvailableMoneyAndLeavesAllocationUnchanged() {
        var source = wallet("300000", true); var destination = wallet("0", true);
        allocate(source, "100000");
        error(create(input(source, destination, "200001"), key()), 409, "INSUFFICIENT_AVAILABLE_BALANCE");
        assertThat(count("transfers")).isZero();
        assertThat(create(input(source, destination, "200000"), key()).getStatusCode().value()).isEqualTo(201);
        money(source, "100000", "100000", "0"); money(destination, "200000", "0", "200000");
        assertThat(count("goal_entries")).isEqualTo(1);
    }

    @Test void closedSourceAndDestinationAreRejectedButHistoryStaysReadable() {
        var source = wallet("10", false); var destination = wallet("0", false);
        var body = input(source, destination, "10"); String key = key(); var transfer = create(body, key).getBody();
        assertThat(close(source).getStatusCode().value()).isEqualTo(200);
        assertThat(get("/api/v1/transfers?walletId="+source.get("id").asText()).getBody().get("items").get(0)).isEqualTo(transfer);
        assertThat(get("/api/v1/activities?walletId="+source.get("id").asText()).getBody().get("items").size()).isEqualTo(1);
        error(create(input(destination, source, "1"), key()), 409, "CONCURRENT_MODIFICATION");
        error(create(input(source, destination, "1"), key()), 409, "CONCURRENT_MODIFICATION");
        assertThat(create(body, key).getBody()).isEqualTo(transfer); // Replay remains valid after source closes.
    }

    @Test void bothWalletsAndReadFiltersMustBelongToTheCaller() {
        var own = wallet("100", false);
        String other = account("other@example.test");
        var foreign = call("POST", "/api/v1/wallets", Map.of("name", "Other", "kind", "REGULAR", "openingBalance", "100"), other, key()).getBody();
        error(create(input(own, foreign, "1"), key()), 404, "RESOURCE_NOT_FOUND");
        error(create(input(foreign, own, "1"), key()), 404, "RESOURCE_NOT_FOUND");
        var missing = input(own, foreign, "1"); missing.put("destinationWalletId", "9223372036854775807");
        error(create(missing, key()), 404, "RESOURCE_NOT_FOUND");
        for (String route : List.of("/api/v1/transfers", "/api/v1/activities")) {
            error(get(route+"?walletId="+foreign.get("id").asText()), 404, "RESOURCE_NOT_FOUND");
            error(get(route+"?walletId=9223372036854775807"), 404, "RESOURCE_NOT_FOUND");
            assertThat(call("GET", route, null, other, null).getBody().get("totalElements").asText()).isEqualTo("0");
        }
        assertThat(count("transfers")).isZero();
    }

    @Test void corruptCrossOwnerSqlFixtureIsNotExposedToEitherOwner() {
        var own = wallet("100", false); String other = account("other@example.test");
        var foreign = call("POST", "/api/v1/wallets", Map.of("name", "Other", "kind", "REGULAR", "openingBalance", "100"), other, key()).getBody();
        jdbc.update("INSERT INTO transfers(source_wallet_id,destination_wallet_id,amount,occurred_on) VALUES (?,?,1,'2026-11-26')", own.get("id").asLong(), foreign.get("id").asLong());
        for (String route : List.of("/api/v1/transfers", "/api/v1/activities")) {
            assertThat(get(route).getBody().get("items").size()).isZero();
            assertThat(call("GET", route, null, other, null).getBody().get("items").size()).isZero();
        }
    }

    @Test void authenticationAppendOnlyAndFutureModulesRemainEnforced() {
        var a = wallet("100", false); var b = wallet("0", false);
        error(call("POST", "/api/v1/transfers", input(a, b, "1"), null, key()), 401, "INVALID_TOKEN");
        error(call("GET", "/api/v1/transfers", null, null, null), 401, "INVALID_TOKEN");
        error(call("GET", "/api/v1/activities", null, null, null), 401, "INVALID_TOKEN");
        var transfer = created(input(a, b, "1")); String path = "/api/v1/transfers/"+transfer.get("id").asText();
        for (String method : List.of("PATCH", "DELETE", "GET")) {
            var r = request(method, path, null, token, null);
            error(r, 403, "ACCESS_DENIED"); // These routes do not exist in the contract, so do not record them.
        }
        for (String path2 : List.of("/api/v1/voice/parse")) {
            error(call("POST", path2, null, token, null), 415, "UNSUPPORTED_AUDIO_FORMAT");
        }
    }

    @Test void strictMoneyIdsDistinctWalletsAndUnknownFields() throws Exception {
        var a = wallet("100", false); var b = wallet("0", false);
        for (Object amount : List.of("0", "-1", "01", "1.1", "1,000", " 1", "1000000000000000", 1, true)) {
            var body = input(a, b, "1"); body.put("amount", amount); error(create(body, key()), 400, "INVALID_REQUEST");
        }
        for (String field : List.of("sourceWalletId", "destinationWalletId")) {
            for (Object id : List.of("0", "01", "-1", "9223372036854775808", 1, true)) {
                var body = input(a, b, "1"); body.put(field, id); error(create(body, key()), 400, "INVALID_REQUEST");
            }
            var missing = input(a, b, "1"); missing.remove(field); error(create(missing, key()), 400, "INVALID_REQUEST");
        }
        error(create(input(a, a, "1"), key()), 400, "INVALID_REQUEST");
        for (String field : List.of("userId", "currency", "fee", "type", "source", "version", "balance")) {
            var body = input(a, b, "1"); body.put(field, "1"); error(create(body, key()), 400, "INVALID_REQUEST");
        }
        String raw = json.writeValueAsString(input(a, b, "1"));
        error(create(raw.substring(0, raw.length()-1)+",\"amount\":\"2\"}", key()), 400, "INVALID_REQUEST");
        error(create(input(a, b, "1"), null), 400, "INVALID_REQUEST");
        for (String invalid : List.of("", "not-uuid", "00000000-0000-1000-8000-000000000000")) error(create(input(a, b, "1"), invalid), 400, "INVALID_REQUEST");
        assertThat(count("transfers")).isZero();
    }

    @Test void maximumFifteenDigitInputTransfersWithoutRounding() {
        var a = wallet("999999999999999", false); var b = wallet("0", false);
        var transfer = created(input(a, b, "999999999999999"));
        assertThat(transfer.get("amount").asText()).isEqualTo("999999999999999");
        money(a, "0", "0", "0"); money(b, "999999999999999", "0", "999999999999999");
    }

    @Test void dateMinimumStrictCalendarAndVietnamTodayAreChecked() {
        clock.advance(Duration.between(clock.instant(), clock.instant().atZone(ZoneOffset.UTC).toLocalDate().plusDays(1).atTime(17,30).toInstant(ZoneOffset.UTC)));
        token = login("owner@example.test");
        var a = wallet("100", false); var b = wallet("0", false); var body = input(a, b, "1");
        var today = LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh")));
        body.put("occurredOn", today.toString()); assertThat(create(body, key()).getStatusCode().value()).isEqualTo(201);
        body.put("occurredOn", today.plusDays(1).toString()); error(create(body, key()), 422, "FUTURE_TRANSACTION_DATE");
        body.put("occurredOn", "1900-01-01"); assertThat(create(body, key()).getStatusCode().value()).isEqualTo(201);
        body.put("occurredOn", "1899-12-31"); error(create(body, key()), 400, "INVALID_REQUEST");
        for (String date : List.of("2026-02-29", "2026-11-31", "2026-1-01", "2026-01-01T00:00:00Z", "0000-01-01")) {
            body.put("occurredOn", date); error(create(body, key()), 400, "INVALID_DATE_FORMAT");
        }
        body.put("occurredOn", "2024-02-29"); assertThat(create(body, key()).getStatusCode().value()).isEqualTo(201);
    }

    @Test void nullableNotesSupport255UnicodeCodePointsButNot256() {
        var a = wallet("100", false); var b = wallet("0", false); var body = input(a, b, "1");
        body.put("note", "😀".repeat(255)); var transfer = created(body);
        assertThat(transfer.get("note").asText()).isEqualTo("😀".repeat(255));
        body.put("note", "😀".repeat(256)); error(create(body, key()), 400, "INVALID_REQUEST");
        body.put("note", null); assertThat(created(body).get("note").isNull()).isTrue();
    }

    @Test void idempotencyNormalizesPropertyOrderAndNullNoteAndConflictsOnChangedPayload() throws Exception {
        var a = wallet("100", false); var b = wallet("0", false); String key = key(); var body = input(a, b, "10");
        var original = create(body, key).getBody();
        var reordered = new LinkedHashMap<String,Object>(); reordered.put("note", null); body.forEach(reordered::put);
        assertThat(create(json.writeValueAsString(reordered), key.toUpperCase(Locale.ROOT)).getBody()).isEqualTo(original);
        body.put("amount", "11"); error(create(body, key), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(count("transfers")).isEqualTo(1); money(a, "90", "0", "90"); money(b, "10", "0", "10");
    }

    @Test void idempotencyIsScopedByOwnerAndOperationPath() {
        var a = wallet("100", false); var b = wallet("0", false); String key = key();
        assertThat(create(input(a, b, "1"), key).getStatusCode().value()).isEqualTo(201);
        error(call("POST", "/api/v1/wallets", Map.of("name", "Key conflict", "kind", "REGULAR", "openingBalance", "0"), token, key), 409, "IDEMPOTENCY_KEY_REUSED");
        error(call("POST", "/api/v1/transactions", transactionInput(a, "INCOME", "1"), token, key), 409, "IDEMPOTENCY_KEY_REUSED");
        String other = account("other@example.test");
        var c = call("POST", "/api/v1/wallets", Map.of("name", "C", "kind", "REGULAR", "openingBalance", "10"), other, key()).getBody();
        var d = call("POST", "/api/v1/wallets", Map.of("name", "D", "kind", "REGULAR", "openingBalance", "0"), other, key()).getBody();
        assertThat(call("POST", "/api/v1/transfers", input(c, d, "1"), other, key).getStatusCode().value()).isEqualTo(201);
    }

    @Test void failureAfterInsertRollsBackBothBalancesTransferAndKey() {
        var a = wallet("100", false); var b = wallet("0", false); String key = key();
        doThrow(new IllegalStateException("Injected after transfer insert")).when(idempotencyTarget).complete(any(), eq(201), any());
        error(create(input(a, b, "10"), key), 500, "INTERNAL_ERROR");
        assertThat(count("transfers")).isZero(); assertThat(count("transactions")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_requests WHERE request_key=?", Long.class, key)).isZero();
        money(a, "100", "0", "100"); money(b, "0", "0", "0");
        reset(idempotencyTarget);
        assertThat(create(input(a, b, "10"), key).getStatusCode().value()).isEqualTo(201);
        money(a, "90", "0", "90"); money(b, "10", "0", "10");
    }

    @Test void reverseTransferIsASeparateAppendOnlyRecordAndRestoresBalances() {
        var a = wallet("100", false); var b = wallet("0", false);
        var forward = created(input(a, b, "60")); var reverse = created(input(b, a, "60"));
        assertThat(reverse.get("id")).isNotEqualTo(forward.get("id"));
        money(a, "100", "0", "100"); money(b, "0", "0", "0");
        assertThat(count("transfers")).isEqualTo(2); assertThat(count("transactions")).isZero();
        assertThat(get("/api/v1/activities?kind=TRANSFER").getBody().get("items").size()).isEqualTo(2);
    }

    @Test void simultaneousSameKeyReturnsTwoIdenticalSuccessesAndOneTransfer() throws Exception {
        var a = wallet("100", false); var b = wallet("0", false); String key = key(); var body = input(a, b, "10");
        var pair = parallel(() -> create(body, key), () -> create(body, key));
        assertThat(pair).allSatisfy(r -> assertThat(r.getStatusCode().value()).isEqualTo(201));
        assertThat(pair.get(0).getBody()).isEqualTo(pair.get(1).getBody()); assertThat(count("transfers")).isEqualTo(1);
        money(a, "90", "0", "90"); money(b, "10", "0", "10");
    }

    @Test void simultaneousSameKeyDifferentPayloadHasOneSuccessAndOneConflict() throws Exception {
        var a = wallet("100", false); var b = wallet("0", false); String key = key();
        var pair = parallel(() -> create(input(a, b, "10"), key), () -> create(input(a, b, "20"), key));
        assertThat(pair.stream().map(r -> r.getStatusCode().value())).containsExactlyInAnyOrder(201, 409);
        error(pair.stream().filter(r -> r.getStatusCode().value()==409).findFirst().orElseThrow(), 409, "IDEMPOTENCY_KEY_REUSED");
        assertThat(count("transfers")).isEqualTo(1);
    }

    @Test void competingTransfersCannotSpendAllocatedOrAlreadySpentMoney() throws Exception {
        var a = wallet("300000", true); var b = wallet("0", false); var c = wallet("0", false); allocate(a, "100000");
        var pair = parallel(() -> create(input(a, b, "150000"), key()), () -> create(input(a, c, "150000"), key()));
        assertThat(pair.stream().map(r -> r.getStatusCode().value())).containsExactlyInAnyOrder(201, 409);
        error(pair.stream().filter(r -> r.getStatusCode().value()==409).findFirst().orElseThrow(), 409, "INSUFFICIENT_AVAILABLE_BALANCE");
        money(a, "150000", "100000", "50000"); assertThat(count("transfers")).isEqualTo(1);
    }

    @Test void transferAndExpenseCompeteForTheSameWalletLock() throws Exception {
        var a = wallet("200", false); var b = wallet("0", false);
        var pair = parallel(() -> create(input(a, b, "150"), key()),
                () -> call("POST", "/api/v1/transactions", transactionInput(a, "EXPENSE", "150"), token, key()));
        assertThat(pair.stream().map(r -> r.getStatusCode().value())).containsExactlyInAnyOrder(201, 409);
        error(pair.stream().filter(r -> r.getStatusCode().value()==409).findFirst().orElseThrow(), 409, "INSUFFICIENT_AVAILABLE_BALANCE");
        money(a, "50", "0", "50"); money(b, pair.get(0).getStatusCode().value()==201?"150":"0", "0", pair.get(0).getStatusCode().value()==201?"150":"0");
    }

    @Test void oppositeTransfersAcquireWalletsInAscendingIdOrderWithoutDeadlock() throws Exception {
        var a = wallet("200", false); var b = wallet("200", false);
        var pair = parallel(() -> create(input(a, b, "100"), key()), () -> create(input(b, a, "100"), key()));
        assertThat(pair).allSatisfy(r -> assertThat(r.getStatusCode().value()).isEqualTo(201));
        money(a, "200", "0", "200"); money(b, "200", "0", "200"); assertThat(count("transfers")).isEqualTo(2);
    }

    @Test void closingDestinationAndTransferCannotPutMoneyIntoAClosedWallet() throws Exception {
        var a = wallet("100", false); var b = wallet("0", false);
        var pair = parallel(() -> create(input(a, b, "100"), key()), () -> close(b));
        int transfer = pair.get(0).getStatusCode().value(), closed = pair.get(1).getStatusCode().value();
        assertThat((transfer==201 && closed==409) || (transfer==409 && closed==200)).isTrue();
        money(a, transfer==201?"0":"100", "0", transfer==201?"0":"100");
        money(b, transfer==201?"100":"0", "0", transfer==201?"100":"0");
    }

    @Test void destinationOverflowAndBusinessErrorsDoNotConsumeKeyOrDebitSource() {
        var a = wallet("10", false); var b = wallet("0", false);
        jdbc.update("INSERT INTO transactions(wallet_id,category_code,type,amount,occurred_on,source) VALUES (?,'SALARY','INCOME',9999999999999999999,'2026-11-26','MANUAL')", b.get("id").asLong());
        String key = key(); error(create(input(a, b, "1"), key), 409, "CONCURRENT_MODIFICATION");
        money(a, "10", "0", "10"); money(b, "9999999999999999999", "0", "9999999999999999999");
        assertThat(count("transfers")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_requests WHERE request_key=?", Long.class, key)).isZero();
        jdbc.update("DELETE FROM transactions WHERE wallet_id=?", b.get("id").asLong());
        assertThat(create(input(a, b, "1"), key).getStatusCode().value()).isEqualTo(201);
    }

    @Test void transferListFiltersEitherEndpointInclusiveDatesAndUsesDateThenNumericIdSort() {
        var a = wallet("100", false); var b = wallet("100", false); var c = wallet("100", false);
        var old = input(a, b, "1"); old.put("occurredOn", "2026-11-01"); var first = created(old);
        var low = created(input(b, a, "1")); var high = created(input(a, c, "1"));
        var page = get("/api/v1/transfers?size=2").getBody();
        assertThat(page.get("items").get(0)).isEqualTo(high); assertThat(page.get("items").get(1)).isEqualTo(low);
        assertThat(page.get("totalElements").asText()).isEqualTo("3"); assertThat(page.get("totalPages").asInt()).isEqualTo(2);
        assertThat(get("/api/v1/transfers?page=1&size=2").getBody().get("items").get(0)).isEqualTo(first);
        assertThat(get("/api/v1/transfers?walletId="+b.get("id").asText()).getBody().get("items").size()).isEqualTo(2);
        assertThat(get("/api/v1/transfers?from=2026-11-26&to=2026-11-26").getBody().get("items").size()).isEqualTo(2);
        assertThat(get("/api/v1/transfers?to=2026-11-01").getBody().get("items").size()).isEqualTo(1);
        assertThat(get("/api/v1/transfers?from=2026-12-01").getBody().get("totalPages").asInt()).isZero();
        assertThat(get("/api/v1/transfers?page=99").getBody().get("items").size()).isZero();
    }

    @Test void activitiesIncludeLiveTransactionsAndOneTransferButNoAllocationOrDeletedRows() {
        var a = wallet("100", true); var b = wallet("0", false); allocate(a, "20");
        var income = transaction(a, "INCOME", "10"); var expense = transaction(a, "EXPENSE", "5");
        var deleted = transaction(a, "EXPENSE", "1");
        assertThat(call("DELETE", "/api/v1/transactions/"+deleted.get("id").asText()+"?version=0", null, token, null).getStatusCode().value()).isEqualTo(204);
        var transfer = created(input(a, b, "10"));
        jdbc.update("UPDATE categories SET active=false WHERE code='FOOD'");
        var items = get("/api/v1/activities").getBody().get("items"); assertThat(items.size()).isEqualTo(3);
        for (var item : items) {
            String kind = item.get("kind").asText();
            assertThat(item.fieldNames()).toIterable().containsExactlyInAnyOrder("kind", "record");
            if (kind.equals("TRANSFER")) assertThat(item.get("record")).isEqualTo(transfer);
            else {
                assertThat(item.get("record").get("type").asText()).isEqualTo(kind);
                assertThat(item.get("record")).isEqualTo(kind.equals("INCOME")?income:expense);
            }
        }
        assertThat(get("/api/v1/activities?walletId="+a.get("id").asText()).getBody().get("totalElements").asText()).isEqualTo("3");
        var destination = get("/api/v1/activities?walletId="+b.get("id").asText()).getBody().get("items");
        assertThat(destination.size()).isEqualTo(1); assertThat(destination.get(0).get("record")).isEqualTo(transfer);
        for (String kind : List.of("INCOME", "EXPENSE", "TRANSFER")) {
            var filtered = get("/api/v1/activities?kind="+kind).getBody().get("items");
            assertThat(filtered.size()).isEqualTo(1); assertThat(filtered.get(0).get("kind").asText()).isEqualTo(kind);
        }
    }

    @Test void activitySortHasFourKeysAndPreservesOverlappingIdsWithoutDuplicatesAcrossPages() {
        var a = wallet("100", false); var b = wallet("100", false);
        for (long id : List.of(2L, 10L, 20L, 30L)) {
            String type = id < 20 ? "EXPENSE" : "INCOME";
            jdbc.update("INSERT INTO transactions(id,wallet_id,category_code,type,amount,occurred_on,source,created_at) VALUES (?,?,?,?,1,'2026-11-25','MANUAL',?)",
                    id, a.get("id").asLong(), type.equals("EXPENSE")?"FOOD":"SALARY", type, id==30?"2026-11-26 03:00:00":"2026-11-26 02:00:00");
        }
        for (long id : List.of(1L, 2L, 10L)) {
            jdbc.update("INSERT INTO transfers(id,source_wallet_id,destination_wallet_id,amount,occurred_on,created_at) VALUES (?,?,?,1,?,?)",
                    id, a.get("id").asLong(), b.get("id").asLong(), id==1?"2026-11-26":"2026-11-25", id==1?"2026-11-26 01:00:00":"2026-11-26 02:00:00");
        }
        List<String> expected = List.of("TRANSFER:1", "INCOME:30", "EXPENSE:10", "EXPENSE:2", "INCOME:20", "TRANSFER:10", "TRANSFER:2");
        assertThat(activityKeys(get("/api/v1/activities").getBody().get("items"))).isEqualTo(expected);
        List<String> paged = new ArrayList<>();
        for (int page=0; page<4; page++) {
            var r = get("/api/v1/activities?page="+page+"&size=2").getBody();
            assertThat(r.get("totalElements").asText()).isEqualTo("7"); assertThat(r.get("totalPages").asInt()).isEqualTo(4);
            paged.addAll(activityKeys(r.get("items")));
        }
        assertThat(paged).isEqualTo(expected).doesNotHaveDuplicates();
        assertThat(get("/api/v1/activities?from=2026-11-26&to=2026-11-26").getBody().get("items").size()).isEqualTo(1);
        assertThat(get("/api/v1/activities?kind=EXPENSE&to=2026-11-25").getBody().get("items").size()).isEqualTo(2);
    }

    @Test void paginationDateWalletAndKindQueryValidationIsStrict() {
        for (String route : List.of("/api/v1/transfers", "/api/v1/activities")) {
            for (String query : List.of("page=-1", "page=2147483648", "page=1.5", "size=0", "size=101", "size=true", "walletId=0", "walletId=9223372036854775808", "from=2026-02-30", "from=2026-11-27&to=2026-11-26", "sort=amount", "userId=1", "page=0&page=1")) {
                assertThat(get(route+"?"+query).getStatusCode().value()).isEqualTo(400);
            }
            var empty = get(route).getBody(); assertThat(empty.get("items").size()).isZero();
            assertThat(empty.get("page").asInt()).isZero(); assertThat(empty.get("size").asInt()).isEqualTo(20);
            assertThat(empty.get("totalElements").asText()).isEqualTo("0"); assertThat(empty.get("totalPages").asInt()).isZero();
        }
        for (String query : List.of("kind=UNKNOWN", "kind=income", "kind=", "kind=TRANSFER&kind=INCOME", "type=EXPENSE")) {
            error(get("/api/v1/activities?"+query), 400, "INVALID_REQUEST");
        }
        error(get("/api/v1/transfers?kind=TRANSFER"), 400, "INVALID_REQUEST");
        var a = wallet("1", false); var b = wallet("0", false);
        error(call("POST", "/api/v1/transfers?other=1", input(a, b, "1"), token, key()), 400, "INVALID_REQUEST");
    }

    private List<String> activityKeys(JsonNode items) {
        List<String> result = new ArrayList<>(); for (var item : items) result.add(item.get("kind").asText()+":"+item.get("record").get("id").asText()); return result;
    }
    private void allocate(JsonNode w, String amount) {
        jdbc.update("INSERT INTO savings_goals(user_id,wallet_id,name,target_amount,deadline) VALUES (?,?,'Fixture',999999999,'2090-01-01')", owner, w.get("id").asLong());
        long goal = jdbc.queryForObject("SELECT MAX(id) FROM savings_goals WHERE wallet_id=?", Long.class, w.get("id").asLong());
        jdbc.update("INSERT INTO goal_entries(goal_id,type,amount) VALUES (?,'ALLOCATE',?)", goal, new java.math.BigDecimal(amount));
    }
    private long count(String table) { return jdbc.queryForObject("SELECT COUNT(*) FROM "+table, Long.class); }
    private JsonNode wallet(String opening, boolean savings) {
        var r = call("POST", "/api/v1/wallets", Map.of("name", "Wallet "+key(), "kind", savings?"SAVINGS":"REGULAR", "openingBalance", opening), token, key());
        assertThat(r.getStatusCode().value()).isEqualTo(201); return r.getBody();
    }
    private ResponseEntity<JsonNode> close(JsonNode w) { return call("POST", "/api/v1/wallets/"+w.get("id").asText()+"/close", Map.of("version", 0), token, null); }
    private void money(JsonNode w, String balance, String allocated, String available) {
        var r = get("/api/v1/wallets/"+w.get("id").asText()); assertThat(r.getStatusCode().value()).isEqualTo(200);
        assertThat(r.getBody().get("balance").asText()).isEqualTo(balance); assertThat(r.getBody().get("allocated").asText()).isEqualTo(allocated); assertThat(r.getBody().get("available").asText()).isEqualTo(available);
    }
    private Map<String,Object> input(JsonNode source, JsonNode destination, String amount) {
        var body = new LinkedHashMap<String,Object>(); body.put("sourceWalletId", source.get("id").asText()); body.put("destinationWalletId", destination.get("id").asText()); body.put("amount", amount); body.put("occurredOn", "2026-11-26"); return body;
    }
    private Map<String,Object> transactionInput(JsonNode w, String type, String amount) {
        return Map.of("walletId", w.get("id").asText(), "type", type, "amount", amount, "categoryCode", type.equals("INCOME")?"SALARY":"FOOD", "occurredOn", "2026-11-26", "source", "MANUAL");
    }
    private JsonNode transaction(JsonNode w, String type, String amount) {
        var r = call("POST", "/api/v1/transactions", transactionInput(w, type, amount), token, key()); assertThat(r.getStatusCode().value()).isEqualTo(201); return r.getBody();
    }
    private JsonNode created(Object body) { var r = create(body, key()); assertThat(r.getStatusCode().value()).isEqualTo(201); return r.getBody(); }
    private ResponseEntity<JsonNode> create(Object body, String key) { return call("POST", "/api/v1/transfers", body, token, key); }
    private ResponseEntity<JsonNode> get(String path) { return call("GET", path, null, token, null); }
    private String key() { return UUID.randomUUID().toString(); }
    private String account(String email) {
        var headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        assertThat(http.postForEntity("/api/v1/auth/register", new HttpEntity<>(Map.of("displayName", "Transfer test", "email", email, "password", "TestOnly1234"), headers), JsonNode.class).getStatusCode().value()).isEqualTo(201);
        return login(email);
    }
    private String login(String email) {
        var headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        var r = http.postForEntity("/api/v1/auth/login", new HttpEntity<>(Map.of("email", email, "password", "TestOnly1234"), headers), JsonNode.class);
        assertThat(r.getStatusCode().value()).isEqualTo(200); return r.getBody().get("accessToken").asText();
    }
    private ResponseEntity<JsonNode> request(String method, String path, Object body, String bearer, String key) {
        var headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        if (bearer != null) headers.setBearerAuth(bearer); if (key != null) headers.set("Idempotency-Key", key);
        return http.exchange(path, HttpMethod.valueOf(method), new HttpEntity<>(body, headers), JsonNode.class);
    }
    private ResponseEntity<JsonNode> call(String method, String path, Object body, String bearer, String key) {
        var r = request(method, path, body, bearer, key);
        var sample = new LinkedHashMap<String,Object>(); sample.put("method", method.toLowerCase(Locale.ROOT));
        sample.put("path", path.split("\\?",2)[0].replaceFirst("/(wallets|transactions)/[^/]+", "/$1/{id}"));
        sample.put("status", r.getStatusCode().value()); sample.put("body", r.getBody()); SAMPLES.add(sample); return r;
    }
    private void error(ResponseEntity<JsonNode> r, int status, String code) {
        assertThat(r.getStatusCode().value()).isEqualTo(status); assertThat(r.getBody().get("code").asText()).isEqualTo(code);
        assertThat(r.getBody().get("traceId").asText()).isEqualTo(r.getHeaders().getFirst("X-Trace-Id")); assertThat(r.getBody().get("fieldErrors").isArray()).isTrue();
    }
    private List<ResponseEntity<JsonNode>> parallel(Supplier<ResponseEntity<JsonNode>> a, Supplier<ResponseEntity<JsonNode>> b) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return a.get(); });
            var second = pool.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return b.get(); });
            return List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
        }
    }
}
