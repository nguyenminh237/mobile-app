package com.rinminh.backend_app.report;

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
@Import(ReportFlowIT.TimeConfig.class)
class ReportFlowIT {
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
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @SpyBean IdempotencyService idempotency;
    @SpyBean com.rinminh.backend_app.report.repository.ReportRepository reports;
    @SpyBean org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate named;
    private IdempotencyService idempotencyTarget;
    private String token;
    private long owner;

    @BeforeEach void setup() {
        idempotencyTarget = AopTestUtils.getUltimateTargetObject(idempotency);
        reset(idempotencyTarget);
        var reportTarget = AopTestUtils.<com.rinminh.backend_app.report.repository.ReportRepository>getUltimateTargetObject(reports);
        reset(reportTarget);
        http.getRestTemplate().setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        // Disposable MySQL only: no .env/Compose/DBdev connection.
        for (String table : List.of("recurring_expense_occurrences", "recurring_expenses", "monthly_budgets", "goal_entries", "savings_goals", "transactions", "transfers", "idempotency_requests", "refresh_tokens", "auth_sessions", "wallets", "users")) {
            jdbc.update("DELETE FROM " + table);
        }
        jdbc.update("UPDATE categories SET active=true");
        clock.advance(Duration.ofDays(10));
        token = account("owner@example.test");
        owner = jdbc.queryForObject("SELECT id FROM users WHERE email='owner@example.test'", Long.class);
    }

    @AfterAll static void evidence() throws Exception {
        new ObjectMapper().writeValue(Path.of("target/t09-http-examples.json").toFile(), Map.of(
                "contractVersion", "1.1.0", "tokensRedacted", true,
                "source", "ReportFlowIT real HTTP on isolated MySQL 8.0.36", "samples", SAMPLES));
    }


    @Test void emptyAccountAndEmptyMonthReturnZeroObjectsAndEmptyLists() {
        var overview=ok("/api/v1/overview?month=2026-11");
        assertThat(overview.fieldNames()).toIterable().containsExactlyInAnyOrder("totals","wallets","monthSummary","recentTransactions");
        assertThat(overview.get("totals").get("balance").asText()).isEqualTo("0");
        assertThat(overview.get("totals").get("allocated").asText()).isEqualTo("0");
        assertThat(overview.get("totals").get("available").asText()).isEqualTo("0");
        assertThat(overview.get("totals").get("currency").asText()).isEqualTo("VND");
        assertThat(overview.get("wallets").size()).isZero(); assertThat(overview.get("recentTransactions").size()).isZero();
        summary(overview.get("monthSummary"),"0","0","0");
        var report=ok("/api/v1/reports/monthly?month=2026-11"); summary(report,"0","0","0");
        assertThat(report.get("walletId").isNull()).isTrue(); assertThat(report.get("expenseByCategory").size()).isZero();
    }

    @Test void handCalculatedMultiWalletFixtureDoesNotMultiplyRowsOrCountTransfersAndGoalEntries() {
        var bidv=wallet("300000",true); var mb=wallet("500000",false); var cash=wallet("200000",false);
        tx(bidv,"INCOME","100000","SALARY","2026-11-01");
        tx(bidv,"EXPENSE","50000","FOOD","2026-11-02");
        tx(mb,"EXPENSE","30000","TRANSPORT","2026-11-03");
        tx(cash,"EXPENSE","20000","FOOD","2026-11-04");
        tx(cash,"INCOME","70000","SALARY","2026-10-31");
        var transfer=Map.of("sourceWalletId",mb.get("id").asText(),"destinationWalletId",bidv.get("id").asText(),"amount","100000","occurredOn","2026-11-05");
        assertThat(call("POST","/api/v1/transfers",transfer,token,key()).getStatusCode().value()).isEqualTo(201);
        var goal=call("POST","/api/v1/goals",Map.of("walletId",bidv.get("id").asText(),"name","Emergency","targetAmount","500000","deadline","2090-01-01"),token,key()).getBody();
        for(String amount:List.of("100000","50000")) assertThat(call("POST","/api/v1/goals/"+goal.get("id").asText()+"/entries",Map.of("type","ALLOCATE","amount",amount),token,key()).getStatusCode().value()).isEqualTo(201);
        assertThat(call("POST","/api/v1/goals/"+goal.get("id").asText()+"/entries",Map.of("type","RELEASE","amount","30000"),token,key()).getStatusCode().value()).isEqualTo(201);
        var overview=ok("/api/v1/overview?month=2026-11");
        summary(overview.get("monthSummary"),"100000","100000","0");
        assertThat(overview.get("wallets").size()).isEqualTo(3);
        assertThat(overview.get("totals").get("balance").asText()).isEqualTo("1070000");
        assertThat(overview.get("totals").get("allocated").asText()).isEqualTo("120000");
        assertThat(overview.get("totals").get("available").asText()).isEqualTo("950000");
        var report=ok("/api/v1/reports/monthly?month=2026-11"); summary(report,"100000","100000","0");
        var categories=report.get("expenseByCategory"); assertThat(categories.size()).isEqualTo(2);
        category(categories.get(0),"FOOD","70000","70"); category(categories.get(1),"TRANSPORT","30000","30");
        var filtered=ok("/api/v1/reports/monthly?month=2026-11&walletId="+bidv.get("id").asText()); summary(filtered,"100000","50000","50000");
        assertThat(filtered.get("walletId").asText()).isEqualTo(bidv.get("id").asText());
        category(filtered.get("expenseByCategory").get(0),"FOOD","50000","100");
    }

    @Test void currentBalanceIsIndependentOfRequestedMonthAndRecentSpansAllHistory() {
        var w=wallet("100",false); tx(w,"INCOME","20","SALARY","2026-10-20"); tx(w,"EXPENSE","10","FOOD","2026-11-20");
        var old=ok("/api/v1/overview?month=2026-10"); var future=ok("/api/v1/overview?month=2090-01");
        assertThat(old.get("totals")).isEqualTo(future.get("totals")); assertThat(old.get("totals").get("balance").asText()).isEqualTo("110");
        summary(old.get("monthSummary"),"20","0","20"); summary(future.get("monthSummary"),"0","0","0");
        assertThat(old.get("recentTransactions")).isEqualTo(future.get("recentTransactions")); assertThat(future.get("recentTransactions").size()).isEqualTo(2);
        summary(ok("/api/v1/reports/monthly?month=2026-11"),"0","10","-10");
    }

    @Test void recentReturnsOnlyFiveLiveTransactionsInOccurredOnThenNumericIdOrderWithLabels() {
        var w=wallet("1000",false); var b=wallet("1000",false);
        for(long id:List.of(2L,10L,20L,30L,40L,50L,60L)) {
            jdbc.update("INSERT INTO transactions(id,wallet_id,category_code,type,amount,occurred_on,source,created_at,deleted_at) VALUES (?,?,'FOOD','EXPENSE',1,?,'VOICE',?,?)",id,
                    id==40?b.get("id").asLong():w.get("id").asLong(),id==2?"2026-11-28":"2026-11-27",
                    id==10?"2026-11-28 10:00:00":"2026-11-26 01:00:00",id==60?"2026-11-28 11:00:00":null);
        }
        jdbc.update("UPDATE categories SET active=false WHERE code='FOOD'");
        var recent=ok("/api/v1/overview?month=2026-01").get("recentTransactions");
        List<String> ids=new ArrayList<>(); for(var r:recent) ids.add(r.get("id").asText());
        assertThat(ids).containsExactly("2","50","40","30","20");
        var row=recent.get(2); assertThat(row.get("walletName").asText()).isEqualTo(b.get("name").asText());
        assertThat(row.get("categoryLabel").asText()).isNotBlank(); assertThat(row.get("source").asText()).isEqualTo("VOICE");
        assertThat(row.get("note").isNull()).isTrue(); assertThat(row.get("createdAt").asText()).endsWith("Z");
    }

    @Test void softDeletedEntriesAreExcludedAndInactiveCategoriesStillReportHistory() {
        var w=wallet("1000",false); var a=tx(w,"EXPENSE","50","FOOD","2026-11-01"); tx(w,"EXPENSE","30","TRANSPORT","2026-11-01");
        jdbc.update("UPDATE transactions SET deleted_at=UTC_TIMESTAMP(6) WHERE id=?",a.get("id").asLong());
        jdbc.update("UPDATE categories SET active=false WHERE code='TRANSPORT'");
        var report=ok("/api/v1/reports/monthly?month=2026-11"); summary(report,"0","30","-30");
        assertThat(report.get("expenseByCategory").size()).isEqualTo(1); category(report.get("expenseByCategory").get(0),"TRANSPORT","30","100");
        assertThat(ok("/api/v1/overview?month=2026-11").get("totals").get("balance").asText()).isEqualTo("970");
    }

    @Test void closedWalletBalancesAndMonthlyHistoryRemainVisible() {
        var w=wallet("0",false); tx(w,"INCOME","100","SALARY","2026-11-01"); tx(w,"EXPENSE","100","FOOD","2026-11-02");
        assertThat(close(w).getStatusCode().value()).isEqualTo(200);
        var overview=ok("/api/v1/overview?month=2026-11"); assertThat(overview.get("wallets").size()).isEqualTo(1);
        assertThat(overview.get("wallets").get(0).get("closedAt").isNull()).isFalse(); summary(overview.get("monthSummary"),"100","100","0");
        String wallet = w.get("id").asText();
        var report = ok("/api/v1/reports/monthly?month=2026-11&walletId="+wallet);
        summary(report,"100","100","0");
        var category = report.get("expenseByCategory").get(0);
        var details = ok("/api/v1/transactions?walletId=" + wallet + "&type=EXPENSE&categoryCode="
                + category.get("categoryCode").asText() + "&from=2026-11-01&to=2026-11-30");
        assertThat(details.get("items").size()).isEqualTo(1);
        assertThat(details.at("/items/0/amount").asText()).isEqualTo(category.get("amount").asText());
        assertThat(overview.get("recentTransactions").size()).isEqualTo(2);
    }

    @Test void monthUsesOccurredOnCalendarIncludingLeapDayAndDecemberBoundary() {
        var w=wallet("1000",false);
        for(String date:List.of("2024-01-31","2024-02-01","2024-02-29","2024-03-01","2025-12-31","2026-01-01")) tx(w,"EXPENSE","10","FOOD",date);
        // Technical UTC timestamp is deliberately unrelated to the calendar date used for reporting.
        jdbc.update("UPDATE transactions SET created_at='2026-11-28 18:00:00', updated_at='2026-11-28 18:00:00'");
        summary(ok("/api/v1/reports/monthly?month=2024-02"),"0","20","-20");
        summary(ok("/api/v1/reports/monthly?month=2024-03"),"0","10","-10");
        summary(ok("/api/v1/reports/monthly?month=2025-12"),"0","10","-10");
        summary(ok("/api/v1/reports/monthly?month=2026-01"),"0","10","-10");
        summary(ok("/api/v1/reports/monthly?month=2026-11"),"0","0","0");
        for(String month:List.of("0001-01","9999-12")) summary(ok("/api/v1/reports/monthly?month="+month),"0","0","0");
    }

    @Test void percentagesUseTwoDecimalRoundingAndStableOrderAtTiedAmounts() {
        var w=wallet("100",false);
        for(String code:List.of("FOOD","TRANSPORT","SHOPPING")) tx(w,"EXPENSE","1",code,"2026-11-01");
        var rows=ok("/api/v1/reports/monthly?month=2026-11").get("expenseByCategory"); assertThat(rows.size()).isEqualTo(3);
        category(rows.get(0),"FOOD","1","33.33"); category(rows.get(1),"SHOPPING","1","33.33"); category(rows.get(2),"TRANSPORT","1","33.33");
    }

    @Test void strictMonthWalletAndUnknownDuplicateQueryValidation() {
        for(String path:List.of("/api/v1/overview","/api/v1/reports/monthly")) {
            error(get(path),400,"INVALID_REQUEST");
            for(String month:List.of("","2026-1","2026-00","2026-13","0000-01","2026-11-01","2026-11T00:00:00Z","10000-01","abc")) error(get(path+"?month="+month),400,"INVALID_DATE_FORMAT");
            for(String query:List.of("month=2026-11&month=2026-10","month=2026-11&userId=1","month=2026-11&page=0","month=2026-11&sort=amount")) error(get(path+"?"+query),400,"INVALID_REQUEST");
        }
        error(get("/api/v1/overview?month=2026-11&walletId=1"),400,"INVALID_REQUEST");
        for(String id:List.of("","0","01","-1","1.5","9223372036854775808","true")) error(get("/api/v1/reports/monthly?month=2026-11&walletId="+id),400,"INVALID_REQUEST");
        error(get("/api/v1/reports/monthly?month=2026-11&walletId=1&walletId=2"),400,"INVALID_REQUEST");
    }

    @Test void ownerScopeAndAuthenticationApplyToOverviewSummaryCategoriesAndRecent() {
        var w=wallet("100",false); tx(w,"EXPENSE","10","FOOD","2026-11-01"); String other=account("other@example.test");
        var otherOverview=call("GET","/api/v1/overview?month=2026-11",null,other,null).getBody();
        assertThat(otherOverview.get("wallets").size()).isZero(); assertThat(otherOverview.get("recentTransactions").size()).isZero(); summary(otherOverview.get("monthSummary"),"0","0","0");
        summary(call("GET","/api/v1/reports/monthly?month=2026-11",null,other,null).getBody(),"0","0","0");
        error(call("GET","/api/v1/reports/monthly?month=2026-11&walletId="+w.get("id").asText(),null,other,null),404,"RESOURCE_NOT_FOUND");
        error(get("/api/v1/reports/monthly?month=2026-11&walletId=9223372036854775807"),404,"RESOURCE_NOT_FOUND");
        for(String path:List.of("/api/v1/overview?month=2026-11","/api/v1/reports/monthly?month=2026-11")) error(call("GET",path,null,null,null),401,"INVALID_TOKEN");
        error(call("POST","/api/v1/voice/parse",null,token,null),415,"UNSUPPORTED_AUDIO_FORMAT");
    }

    @Test void responseMoneySupportsNineteenDigitsAndNegativeNetWithoutRounding() {
        var w=wallet("1",false);
        jdbc.update("UPDATE wallets SET opening_balance=9999999999999999999 WHERE id=?",w.get("id").asLong());
        jdbc.update("INSERT INTO transactions(wallet_id,category_code,type,amount,occurred_on,source) VALUES (?,'FOOD','EXPENSE',9999999999999999999,'2026-11-01','MANUAL')",w.get("id").asLong());
        var report=ok("/api/v1/reports/monthly?month=2026-11"); summary(report,"0","9999999999999999999","-9999999999999999999");
        var overview=ok("/api/v1/overview?month=2026-11"); assertThat(overview.get("totals").get("balance").asText()).isEqualTo("0");
        assertThat(overview.get("recentTransactions").get(0).get("amount").asText()).isEqualTo("9999999999999999999");
    }

    @Test void aggregateOverflowReturnsSafeErrorRatherThanInvalidContractMoney() {
        var a=wallet("1",false); var b=wallet("1",false);
        jdbc.update("UPDATE wallets SET opening_balance=6000000000000000000");
        error(get("/api/v1/overview?month=2026-11"),500,"INTERNAL_ERROR");
        for(var w:List.of(a,b)) jdbc.update("INSERT INTO transactions(wallet_id,category_code,type,amount,occurred_on,source) VALUES (?,'SALARY','INCOME',6000000000000000000,'2026-11-01','MANUAL')",w.get("id").asLong());
        var response=get("/api/v1/reports/monthly?month=2026-11"); error(response,500,"INTERNAL_ERROR");
        assertThat(response.getBody().toString()).doesNotContain("SELECT","SUM(","java.","6000000000000000000");
    }

    @Test void overviewKeepsOneSnapshotWhenWalletLedgerAndLabelsChangeBetweenQueries() throws Exception {
        var w=wallet("100",false); tx(w,"EXPENSE","10","FOOD","2026-11-01");
        var reached=new CountDownLatch(1); var release=new CountDownLatch(1);
        var target=AopTestUtils.<com.rinminh.backend_app.report.repository.ReportRepository>getUltimateTargetObject(reports);
        doAnswer(invocation->{var result=invocation.callRealMethod(); reached.countDown(); if(!release.await(15,TimeUnit.SECONDS)) throw new IllegalStateException("Test timed out"); return result;}).when(target).totals(eq(owner),eq(YearMonth.of(2026,11)),isNull());
        try(var pool=Executors.newSingleThreadExecutor()) {
            var future=pool.submit(()->ok("/api/v1/overview?month=2026-11"));
            try {
                assertThat(reached.await(10,TimeUnit.SECONDS)).isTrue(); tx(w,"INCOME","50","SALARY","2026-11-20");
                assertThat(call("PATCH","/api/v1/wallets/"+w.get("id").asText(),Map.of("name","Renamed","version",0),token,null).getStatusCode().value()).isEqualTo(200);
            } finally { release.countDown(); }
            var old=future.get(15,TimeUnit.SECONDS); assertThat(old.get("totals").get("balance").asText()).isEqualTo("90");
            summary(old.get("monthSummary"),"0","10","-10"); assertThat(old.get("recentTransactions").size()).isEqualTo(1);
            assertThat(old.get("recentTransactions").get(0).get("walletName").asText()).isEqualTo(w.get("name").asText());
        }
        reset(target); var now=ok("/api/v1/overview?month=2026-11"); assertThat(now.get("totals").get("balance").asText()).isEqualTo("140"); summary(now.get("monthSummary"),"50","10","40");
    }

    @Test void monthlySummaryAndCategoryBreakdownShareSnapshotDuringConcurrentExpense() throws Exception {
        var w=wallet("100",false); tx(w,"EXPENSE","10","FOOD","2026-11-01");
        var reached=new CountDownLatch(1); var release=new CountDownLatch(1);
        var target=AopTestUtils.<com.rinminh.backend_app.report.repository.ReportRepository>getUltimateTargetObject(reports);
        doAnswer(invocation->{var result=invocation.callRealMethod(); reached.countDown(); if(!release.await(15,TimeUnit.SECONDS)) throw new IllegalStateException("Test timed out"); return result;}).when(target).totals(eq(owner),eq(YearMonth.of(2026,11)),isNull());
        try(var pool=Executors.newSingleThreadExecutor()) {
            var future=pool.submit(()->ok("/api/v1/reports/monthly?month=2026-11"));
            try { assertThat(reached.await(10,TimeUnit.SECONDS)).isTrue(); tx(w,"EXPENSE","30","TRANSPORT","2026-11-02"); }
            finally { release.countDown(); }
            var old=future.get(15,TimeUnit.SECONDS); summary(old,"0","10","-10"); assertThat(old.get("expenseByCategory").size()).isEqualTo(1); category(old.get("expenseByCategory").get(0),"FOOD","10","100");
        }
        reset(target); var now=ok("/api/v1/reports/monthly?month=2026-11"); summary(now,"0","40","-40"); assertThat(now.get("expenseByCategory").size()).isEqualTo(2);
    }

    private JsonNode ok(String path) { var r=get(path); assertThat(r.getStatusCode().value()).isEqualTo(200); return r.getBody(); }

    @Test void budgetsTrackActualExpensesWhenTransactionsMoveMonthsOrAreDeleted() {
        var a = wallet("200", false);
        var b = wallet("200", false);
        var expense = tx(a, "EXPENSE", "30", "FOOD", "2026-11-01");
        tx(b, "EXPENSE", "20", "FOOD", "2026-11-02");
        tx(b, "INCOME", "80", "SALARY", "2026-11-02");
        String base = "/api/v1/budgets";
        for (String month : List.of("2026-10", "2026-11")) {
            assertThat(request("PUT", base + "/" + month + "/FOOD", Map.of("limit", "40"), token, null).getStatusCode().value()).isEqualTo(204);
        }
        assertThat(ok(base + "?month=2026-11").at("/items/0/remaining").asText()).isEqualTo("-10");
        var other = account("budget-other@example.test");
        assertThat(request("GET", base + "?month=2026-11", null, other, null).getBody().get("items").isEmpty()).isTrue();
        String path = "/api/v1/transactions/" + expense.get("id").asText();
        var edit = Map.of("walletId", a.get("id").asText(), "type", "EXPENSE", "amount", "35", "categoryCode", "FOOD", "occurredOn", "2026-10-31", "note", "Updated", "version", 0);
        var changed = request("PATCH", path, edit, token, null);
        assertThat(changed.getStatusCode().value()).isEqualTo(200);
        assertThat(ok(base + "?month=2026-11").at("/items/0/spent").asText()).isEqualTo("20");
        assertThat(ok(base + "?month=2026-10").at("/items/0/remaining").asText()).isEqualTo("5");
        assertThat(request("DELETE", path + "?version=" + changed.getBody().get("version").asText(), null, token, null).getStatusCode().value()).isEqualTo(204);
        assertThat(ok(base + "?month=2026-10").at("/items/0/spent").asText()).isEqualTo("0");
    }

    @Test void concurrentRecurringConfirmationsPostOneExpenseAndCanBeRetried() throws Exception {
        var wallet = wallet("200", false);
        var walletId = wallet.get("id").asText();
        var due = LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh"))).toString();
        var input = Map.of("name", "Internet", "walletId", walletId, "amount", "40", "categoryCode", "BILLS", "firstDueOn", due);
        String base = "/api/v1/recurring-expenses", requestKey = key();
        var created = request("POST", base, input, token, requestKey);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        assertThat(request("POST", base, input, token, requestKey).getBody()).isEqualTo(created.getBody());
        var confirm = base + "/" + created.getBody().get("id").asText() + "/occurrences/" + due;
        var expense = Map.of("walletId", walletId, "amount", "45", "categoryCode", "BILLS", "type", "EXPENSE", "source", "MANUAL", "occurredOn", due);
        var other = account("recurring-other@example.test");
        error(request("POST", confirm + "/confirm", expense, other, null), 404, "RESOURCE_NOT_FOUND");
        var result = parallel(() -> request("POST", confirm + "/confirm", expense, token, null),
                () -> request("POST", confirm + "/confirm", expense, token, null));
        assertThat(result).allSatisfy(response -> assertThat(response.getStatusCode().value()).isEqualTo(200));
        assertThat(result.get(0).getBody()).isEqualTo(result.get(1).getBody());
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(ok(base).get("occurrences").findValuesAsText("dueOn")).doesNotContain(due);
        error(request("POST", confirm + "/skip", null, token, null), 409, "CONCURRENT_MODIFICATION");
    }

    @Test void editingRecurringDateReplacesPendingDatesAndKeepsSettledMonths() {
        var vietnam = ZoneId.of("Asia/Ho_Chi_Minh");
        var now = LocalDate.now(clock.withZone(vietnam));
        var first = YearMonth.from(now).plusMonths(1).atDay(10);
        clock.advance(Duration.between(now.atStartOfDay(), first.atStartOfDay()));
        token = login("owner@example.test");
        var walletId = wallet("200", false).get("id").asText();
        var input = new HashMap<>(Map.of("name", "Internet", "walletId", walletId,
                "amount", "40", "categoryCode", "BILLS", "firstDueOn", first.toString()));
        String base = "/api/v1/recurring-expenses";
        var created = request("POST", base, input, token, key());
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        String rule = base + "/" + created.getBody().get("id").asText();
        String occurrences = rule + "/occurrences/";

        var next = first.plusDays(1);
        input.put("firstDueOn", next.toString());
        assertThat(request("PUT", rule, input, token, null).getStatusCode().value()).isEqualTo(204);
        var schedule = ok(base);
        assertThat(schedule.at("/items/0/firstDueOn").asText()).isEqualTo(next.toString());
        assertThat(schedule.get("occurrences").findValuesAsText("dueOn")).contains(next.toString()).doesNotContain(first.toString());
        error(request("POST", occurrences + first + "/skip", null, token, null), 422, "INVALID_INPUT");

        clock.advance(Duration.ofDays(1));
        token = login("owner@example.test");
        var expense = Map.of("walletId", walletId, "amount", "40", "categoryCode", "BILLS", "type", "EXPENSE",
                "source", "MANUAL", "occurredOn", next.toString());
        String confirmation = occurrences + next + "/confirm";
        var recorded = request("POST", confirmation, expense, token, null);
        assertThat(recorded.getStatusCode().value()).isEqualTo(200);

        var changed = next.plusDays(1);
        input.put("firstDueOn", changed.toString());
        assertThat(request("PUT", rule, input, token, null).getStatusCode().value()).isEqualTo(204);
        assertThat(ok(base).get("occurrences").findValuesAsText("dueOn"))
                .contains(changed.plusMonths(1).toString()).doesNotContain(changed.toString());
        clock.advance(Duration.ofDays(1));
        token = login("owner@example.test");
        error(request("POST", occurrences + changed + "/confirm", expense, token, null), 409, "CONCURRENT_MODIFICATION");
        assertThat(request("POST", confirmation, expense, token, null).getBody()).isEqualTo(recorded.getBody());
        assertThat(count("transactions")).isEqualTo(1);

        input.put("firstDueOn", first.toString());
        error(request("PUT", rule, input, token, null), 422, "INVALID_INPUT");
    }

    @Test void editingWalletMonthCategoryAndSoftDeletingUpdatesReportsWithoutCachedTotals() {
        var a=wallet("1000",false); var b=wallet("1000",false); var expense=tx(a,"EXPENSE","10","FOOD","2026-11-02");
        var edit=new LinkedHashMap<String,Object>(); edit.put("walletId",b.get("id").asText()); edit.put("type","EXPENSE"); edit.put("amount","30");
        edit.put("categoryCode","TRANSPORT"); edit.put("occurredOn","2026-10-31"); edit.put("note",null); edit.put("version",0);
        var response=call("PATCH","/api/v1/transactions/"+expense.get("id").asText(),edit,token,null); assertThat(response.getStatusCode().value()).isEqualTo(200);
        summary(ok("/api/v1/reports/monthly?month=2026-11"),"0","0","0");
        summary(ok("/api/v1/reports/monthly?month=2026-10&walletId="+a.get("id").asText()),"0","0","0");
        var report=ok("/api/v1/reports/monthly?month=2026-10&walletId="+b.get("id").asText()); summary(report,"0","30","-30"); category(report.get("expenseByCategory").get(0),"TRANSPORT","30","100");
        assertThat(call("DELETE","/api/v1/transactions/"+expense.get("id").asText()+"?version="+response.getBody().get("version").asLong(),null,token,null).getStatusCode().value()).isEqualTo(204);
        summary(ok("/api/v1/reports/monthly?month=2026-10"),"0","0","0");
        var overview=ok("/api/v1/overview?month=2026-10"); assertThat(overview.get("recentTransactions").size()).isZero(); assertThat(overview.get("totals").get("balance").asText()).isEqualTo("2000");
    }

    @Test void otherOwnersFinancialRowsCannotAffectAnyOverviewOrBreakdownField() {
        var own=wallet("100",false); tx(own,"EXPENSE","10","FOOD","2026-11-01");
        var before=ok("/api/v1/overview?month=2026-11"); var monthly=ok("/api/v1/reports/monthly?month=2026-11");
        String other=account("other@example.test");
        var foreign=call("POST","/api/v1/wallets",Map.of("name","Foreign","kind","REGULAR","openingBalance","999999999999999"),other,key()).getBody();
        assertThat(call("POST","/api/v1/transactions",Map.of("walletId",foreign.get("id").asText(),"type","EXPENSE","amount","999999999999999","categoryCode","TRANSPORT","occurredOn","2026-11-28","source","MANUAL"),other,key()).getStatusCode().value()).isEqualTo(201);
        assertThat(ok("/api/v1/overview?month=2026-11")).isEqualTo(before);
        assertThat(ok("/api/v1/reports/monthly?month=2026-11")).isEqualTo(monthly);
    }

    @Test void tenThousandRowsUseFixedAggregateCallsAndRecordActualExplainAndLatency() throws Exception {
        var first=wallet("10000000",false);
        clearInvocations(named); ok("/api/v1/overview?month=2026-11"); int smallOverview=reads().size();
        clearInvocations(named); ok("/api/v1/reports/monthly?month=2026-11"); int smallMonthly=reads().size();
        List<JsonNode> wallets=new ArrayList<>(); wallets.add(first); for(int i=1;i<10;i++) wallets.add(wallet("10000000",false));
        List<Object[]> rows=new ArrayList<>();
        for(var w:wallets) for(int i=0;i<1000;i++) rows.add(new Object[]{w.get("id").asLong(),i%2==0?"SALARY":i%4==1?"FOOD":"TRANSPORT",i%2==0?"INCOME":"EXPENSE"});
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status ->
                jdbc.batchUpdate("INSERT INTO transactions(wallet_id,category_code,type,amount,occurred_on,source) VALUES (?,?,?,1,'2026-11-15','MANUAL')",rows));
        assertThat(count("transactions")).isEqualTo(10000);
        clearInvocations(named); long started=System.nanoTime(); var overview=ok("/api/v1/overview?month=2026-11"); double overviewMs=(System.nanoTime()-started)/1_000_000.0;
        var overviewReads=reads(); assertThat(overviewReads.size()).isEqualTo(smallOverview);
        summary(overview.get("monthSummary"),"5000","5000","0"); assertThat(overview.get("wallets").size()).isEqualTo(10);
        assertThat(overview.get("recentTransactions").size()).isEqualTo(5);
        clearInvocations(named); started=System.nanoTime(); var report=ok("/api/v1/reports/monthly?month=2026-11"); double monthlyMs=(System.nanoTime()-started)/1_000_000.0;
        var monthlyReads=reads(); assertThat(monthlyReads.size()).isEqualTo(smallMonthly); summary(report,"5000","5000","0");
        assertThat(report.get("expenseByCategory").size()).isEqualTo(2);
        var allReads=new ArrayList<>(overviewReads); allReads.addAll(monthlyReads);
        List<Map<String,Object>> explains=new ArrayList<>();
        for(var invocation:allReads) {
            String sql=invocation.getArgument(0); var params=invocation.<org.springframework.jdbc.core.namedparam.SqlParameterSource>getArgument(1);
            explains.add(Map.of("sql",sql,"plan",named.queryForList("EXPLAIN "+sql,params)));
        }
        new ObjectMapper().writeValue(Path.of("target/t09-query-evidence.json").toFile(),Map.of(
                "database","isolated MySQL8.0.36","transactions",10000,"wallets",10,"overviewHttpMs",overviewMs,"monthlyHttpMs",monthlyMs,
                "overviewNamedJdbcReads",overviewReads.size(),"monthlyNamedJdbcReads",monthlyReads.size(),
                "note","Single local HTTP measurement, not p95 or SLA; counts cover named JDBC aggregates/labels, not JPA authentication/wallet list reads.","explains",explains));
    }
    private List<org.mockito.invocation.Invocation> reads() {
        return mockingDetails(named).getInvocations().stream().filter(i->List.of("query","queryForObject").contains(i.getMethod().getName())
                && i.getArguments().length>=2 && i.getArgument(0) instanceof String
                && i.getArgument(1) instanceof org.springframework.jdbc.core.namedparam.SqlParameterSource).toList();
    }
    private void summary(JsonNode body,String income,String expense,String net) {
        assertThat(body.get("income").asText()).isEqualTo(income); assertThat(body.get("expense").asText()).isEqualTo(expense); assertThat(body.get("net").asText()).isEqualTo(net);
    }
    private void category(JsonNode body,String code,String amount,String percentage) {
        assertThat(body.get("categoryCode").asText()).isEqualTo(code); assertThat(body.get("amount").asText()).isEqualTo(amount); assertThat(body.get("percentage").decimalValue()).isEqualByComparingTo(percentage);
    }
    private JsonNode tx(JsonNode wallet,String type,String amount,String category,String date) {
        var body=Map.of("walletId",wallet.get("id").asText(),"type",type,"amount",amount,"categoryCode",category,"occurredOn",date,"source","MANUAL");
        var r=call("POST","/api/v1/transactions",body,token,key()); assertThat(r.getStatusCode().value()).isEqualTo(201); return r.getBody();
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
    private Map<String,Object> transactionInput(JsonNode w, String type, String amount) {
        return Map.of("walletId", w.get("id").asText(), "type", type, "amount", amount, "categoryCode", type.equals("INCOME")?"SALARY":"FOOD", "occurredOn", "2026-11-26", "source", "MANUAL");
    }
    private JsonNode transaction(JsonNode w, String type, String amount) {
        var r = call("POST", "/api/v1/transactions", transactionInput(w, type, amount), token, key()); assertThat(r.getStatusCode().value()).isEqualTo(201); return r.getBody();
    }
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
        sample.put("path", path.split("\\?",2)[0].replaceFirst("/(wallets|transactions|goals)/[^/]+", "/$1/{id}"));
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
