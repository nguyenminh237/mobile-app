package com.rinminh.backend_app.saving;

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
@Import(SavingFlowIT.TimeConfig.class)
class SavingFlowIT {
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
        new ObjectMapper().writeValue(Path.of("target/t08-http-examples.json").toFile(), Map.of(
                "contractVersion", "1.1.0", "tokensRedacted", true,
                "source", "SavingFlowIT real HTTP on isolated MySQL 8.0.36", "samples", SAMPLES));
    }


    @Test void oneMillionExampleAllocationsAreIndependentOfTargetsAndDoNotCreateIncomeExpense() {
        var w = wallet("1000000", true);
        var emergency = goal(w, "Emergency", "500000"); var laptop = goal(w, "Laptop", "20000000");
        allocated(emergency, "200000"); allocated(laptop, "400000");
        var first = detail(emergency); var second = detail(laptop);
        assertThat(first.get("currentAmount").asText()).isEqualTo("200000");
        assertThat(first.get("progressPercent").decimalValue()).isEqualByComparingTo("40");
        assertThat(second.get("progressPercent").decimalValue()).isEqualByComparingTo("2");
        assertThat(first.get("availableInWallet").asText()).isEqualTo("400000");
        money(w,"1000000","600000","400000");
        assertThat(count("transactions")).isZero(); assertThat(count("transfers")).isZero();
        assertThat(get("/api/v1/activities").getBody().get("items").size()).isZero();
        assertThat(get("/api/v1/transactions").getBody().get("items").size()).isZero();
        var list = get("/api/v1/goals").getBody().get("items"); assertThat(list.size()).isEqualTo(2);
        assertThat(second.get("remainingAmount").asText()).isEqualTo("19600000");
    }

    @Test void releaseCannotUseAnotherGoalsMoneyAndErrorDoesNotConsumeKey() {
        var w=wallet("100",true); var a=goal(w,"A","50"); var b=goal(w,"B","100");
        allocated(a,"20"); allocated(b,"60"); String retry=key();
        error(entry(a,"RELEASE","21",retry),409,"INSUFFICIENT_AVAILABLE_BALANCE");
        assertThat(entry(a,"RELEASE","20",retry).getStatusCode().value()).isEqualTo(201);
        money(w,"100","60","40"); assertThat(detail(b).get("currentAmount").asText()).isEqualTo("60");
        error(entry(a,"RELEASE","1",key()),409,"INSUFFICIENT_AVAILABLE_BALANCE");
    }

    @Test void completedAndOverdueAreDynamicCompletedTakesPrecedenceAndProgressCanExceed100() {
        var w=wallet("100",true); var a=goal(w,"A","3");
        allocated(a,"4"); assertThat(detail(a).get("status").asText()).isEqualTo("COMPLETED");
        assertThat(detail(a).get("remainingAmount").asText()).isEqualTo("0");
        assertThat(detail(a).get("progressPercent").decimalValue()).isEqualByComparingTo("133.33");
        clock.advance(Duration.ofDays(2)); token=login("owner@example.test");
        assertThat(detail(a).get("status").asText()).isEqualTo("COMPLETED");
        assertThat(entry(a,"RELEASE","2",key()).getStatusCode().value()).isEqualTo(201);
        assertThat(detail(a).get("status").asText()).isEqualTo("OVERDUE");
        var changed=update(a,"New target","1",0);
        assertThat(changed.getStatusCode().value()).isEqualTo(200);
        assertThat(changed.getBody().get("currentAmount").asText()).isEqualTo("2");
        assertThat(changed.getBody().get("status").asText()).isEqualTo("COMPLETED");
    }

    @Test void deadlineIsVietnamCalendarAndMalformedPastOrAfter2100IsRejected() {
        var w=wallet("0",true);
        for (String date:List.of("2026-02-30","2030-1-01","2030-01-01T00:00:00Z","0000-01-01")) {
            var body=goalInput(w,"A","1"); body.put("deadline",date); error(create(body,key()),400,"INVALID_DATE_FORMAT");
        }
        for (String date:List.of(today().minusDays(1).toString(),"2101-01-01")) {
            var body=goalInput(w,"A","1"); body.put("deadline",date); error(create(body,key()),400,"INVALID_REQUEST");
        }
        clock.advance(Duration.between(clock.instant(),today().atTime(17,30).toInstant(ZoneOffset.UTC)));
        token=login("owner@example.test"); // UTC date is now yesterday in Vietnam.
        var body=goalInput(w,"A","1"); body.put("deadline",LocalDate.ofInstant(clock.instant(),ZoneOffset.UTC).toString());
        error(create(body,key()),400,"INVALID_REQUEST");
        body.put("deadline",today().toString()); assertThat(create(body,key()).getStatusCode().value()).isEqualTo(201);
        body.put("deadline","2100-12-31"); assertThat(create(body,key()).getStatusCode().value()).isEqualTo(201);
    }

    @Test void updateUsesVersionAndCannotChangeWalletOrAllocatedAmount() {
        var w=wallet("100",true); var a=goal(w,"A","100"); allocated(a,"80");
        var changed=update(a," B ","50",0); assertThat(changed.getStatusCode().value()).isEqualTo(200);
        assertThat(changed.getBody().get("name").asText()).isEqualTo("B");
        assertThat(changed.getBody().get("currentAmount").asText()).isEqualTo("80");
        assertThat(changed.getBody().get("progressPercent").decimalValue()).isEqualByComparingTo("160");
        error(update(a,"stale","1",0),409,"STALE_RESOURCE");
        var body=updateInput("X","100",1); body.put("walletId",w.get("id").asText());
        error(call("PATCH",path(a),body,token,null),400,"INVALID_REQUEST");
        money(w,"100","80","20");
    }

    @Test void archiveRequiresZeroPreservesHistoryAndBlocksNewWrites() {
        var w=wallet("100",true); var a=goal(w,"A","100"); String allocationKey=key();
        var allocated=entry(a,"ALLOCATE","50",allocationKey).getBody();
        error(archive(a,0),409,"CONCURRENT_MODIFICATION");
        assertThat(entry(a,"RELEASE","50",key()).getStatusCode().value()).isEqualTo(201);
        var archived=archive(a,0); assertThat(archived.getStatusCode().value()).isEqualTo(200);
        assertThat(archived.getBody().get("archivedAt").isNull()).isFalse();
        assertThat(archived.getBody().get("status").asText()).isEqualTo("ACTIVE");
        assertThat(get("/api/v1/goals").getBody().get("items").size()).isZero();
        assertThat(get("/api/v1/goals?includeArchived=true").getBody().get("items").size()).isEqualTo(1);
        assertThat(get(path(a)+"/entries").getBody().get("items").size()).isEqualTo(2);
        assertThat(detail(a)).isEqualTo(archived.getBody());
        error(archive(a,0),409,"STALE_RESOURCE");
        assertThat(archive(a,1).getBody()).isEqualTo(archived.getBody());
        error(update(a,"X","1",1),409,"CONCURRENT_MODIFICATION");
        error(entry(a,"ALLOCATE","1",key()),409,"CONCURRENT_MODIFICATION");
        assertThat(entry(a,"ALLOCATE","50",allocationKey).getBody()).isEqualTo(allocated);
    }

    @Test void closedWalletStillAllowsReadsAndZeroArchiveButRejectsOtherWrites() {
        var w=wallet("0",true); var a=goal(w,"A","1");
        assertThat(close(w).getStatusCode().value()).isEqualTo(200);
        error(create(goalInput(w,"B","1"),key()),409,"CONCURRENT_MODIFICATION");
        error(update(a,"B","1",0),409,"CONCURRENT_MODIFICATION");
        error(entry(a,"ALLOCATE","1",key()),409,"CONCURRENT_MODIFICATION");
        assertThat(detail(a).get("currentAmount").asText()).isEqualTo("0");
        assertThat(get(path(a)+"/entries").getStatusCode().value()).isEqualTo(200);
        assertThat(archive(a,0).getStatusCode().value()).isEqualTo(200);
    }

    @Test void regularWalletRejectedAndNoAutomaticSavingsWalletOrAllocationIsCreated() {
        var w=wallet("100",false); error(create(goalInput(w,"A","1"),key()),400,"INVALID_REQUEST");
        assertThat(count("savings_goals")).isZero(); assertThat(count("goal_entries")).isZero(); assertThat(count("wallets")).isEqualTo(1);
    }

    @Test void ownershipIsEnforcedForWalletGoalAndEveryEntryOperation() {
        var w=wallet("100",true); var a=goal(w,"A","100"); allocated(a,"10"); String other=account("other@example.test");
        error(call("POST","/api/v1/goals",goalInput(w,"X","1"),other,key()),404,"RESOURCE_NOT_FOUND");
        for (String id:List.of(a.get("id").asText(),"9223372036854775807")) {
            String p="/api/v1/goals/"+id;
            error(call("GET",p,null,other,null),404,"RESOURCE_NOT_FOUND");
            error(call("PATCH",p,updateInput("X","1",0),other,null),404,"RESOURCE_NOT_FOUND");
            error(call("POST",p+"/archive",Map.of("version",0),other,null),404,"RESOURCE_NOT_FOUND");
            error(call("POST",p+"/entries",Map.of("type","RELEASE","amount","1"),other,key()),404,"RESOURCE_NOT_FOUND");
            error(call("GET",p+"/entries",null,other,null),404,"RESOURCE_NOT_FOUND");
        }
        assertThat(call("GET","/api/v1/goals?includeArchived=true",null,other,null).getBody().get("items").size()).isZero();
        money(w,"100","10","90");
    }

    @Test void strictInputsNamesMoneyEnumsIdsAndImmutableFields() {
        var w=wallet("100",true); var a=goal(w,"A","1");
        for (Object value:List.of("0","-1","01","1.2","1,000","1000000000000000",1,true)) {
            var body=goalInput(w,"A","1"); body.put("targetAmount",value); error(create(body,key()),400,"INVALID_REQUEST");
            error(call("POST",path(a)+"/entries",Map.of("type","ALLOCATE","amount",value),token,key()),400,"INVALID_REQUEST");
        }
        for (String name:List.of(" ","a".repeat(101))) error(create(goalInput(w,name,"1"),key()),400,"INVALID_REQUEST");
        for (String extra:List.of("userId","balance","currentAmount","archivedAt","version")) {
            var body=goalInput(w,"A","1"); body.put(extra,"1"); error(create(body,key()),400,"INVALID_REQUEST");
        }
        for (Object id:List.of("0","01","9223372036854775808",1)) {
            var body=goalInput(w,"A","1"); body.put("walletId",id); error(create(body,key()),400,"INVALID_REQUEST");
        }
        for (Object type:List.of("UNKNOWN","INCOME","allocate",1)) error(call("POST",path(a)+"/entries",Map.of("type",type,"amount","1"),token,key()),400,"INVALID_REQUEST");
        for (String extra:List.of("walletId","userId","goalId","occurredOn","createdAt","version")) error(call("POST",path(a)+"/entries",Map.of("type","ALLOCATE","amount","1",extra,"1"),token,key()),400,"INVALID_REQUEST");
        var good=goalInput(w,"😀".repeat(100),"999999999999999"); assertThat(create(good,key()).getStatusCode().value()).isEqualTo(201);
        assertThat(count("goal_entries")).isZero();
    }

    @Test void requiredFieldsStrictVersionDuplicateJsonAndNullableUnicodeNotes() throws Exception {
        var w=wallet("100",true); var a=goal(w,"A","10");
        for (String field:List.of("walletId","name","targetAmount","deadline")) {
            var body=goalInput(w,"A","1"); body.remove(field); error(create(body,key()),400,"INVALID_REQUEST");
        }
        for (String field:List.of("name","targetAmount","deadline","version")) {
            var body=updateInput("A","1",0); body.remove(field); error(call("PATCH",path(a),body,token,null),400,"INVALID_REQUEST");
        }
        for (Object version:List.of("0",-1,0.5,true)) {
            var body=updateInput("A","1",0); body.put("version",version); error(call("PATCH",path(a),body,token,null),400,"INVALID_REQUEST");
            error(call("POST",path(a)+"/archive",Map.of("version",version),token,null),400,"INVALID_REQUEST");
        }
        error(call("POST",path(a)+"/entries","{\"type\":\"ALLOCATE\",\"amount\":\"1\",\"amount\":\"2\"}",token,key()),400,"INVALID_REQUEST");
        var note=new LinkedHashMap<String,Object>(Map.of("type","ALLOCATE","amount","1","note","😀".repeat(255)));
        assertThat(call("POST",path(a)+"/entries",note,token,key()).getStatusCode().value()).isEqualTo(201);
        note.put("note","😀".repeat(256)); error(call("POST",path(a)+"/entries",note,token,key()),400,"INVALID_REQUEST");
        note.put("note",null); var r=call("POST",path(a)+"/entries",note,token,key()); assertThat(r.getStatusCode().value()).isEqualTo(201); assertThat(r.getBody().get("note").isNull()).isTrue();
    }

    @Test void queryValidationEntryPaginationAndStableNumericTieSort() {
        var w=wallet("100",true); var a=goal(w,"A","100");
        for (String q:List.of("page=0","walletId=1","includeArchived=1","includeArchived=TRUE","includeArchived=true&includeArchived=false")) error(get("/api/v1/goals?"+q),400,"INVALID_REQUEST");
        for (String q:List.of("page=-1","page=2147483648","size=0","size=101","size=1.5","page=0&page=1","from=2030-01-01","sort=id","walletId=1")) error(get(path(a)+"/entries?"+q),400,"INVALID_REQUEST");
        var empty=get(path(a)+"/entries").getBody(); assertThat(empty.get("size").asInt()).isEqualTo(20); assertThat(empty.get("totalPages").asInt()).isZero();
        for(long id:List.of(2L,10L,20L)) jdbc.update("INSERT INTO goal_entries(id,goal_id,type,amount,created_at) VALUES (?,?,'ALLOCATE',1,?)",id,a.get("id").asLong(),id==20?"2026-11-27 02:00:00":"2026-11-26 02:00:00");
        List<String> ids=new ArrayList<>();
        for(int page=0;page<3;page++) {
            var r=get(path(a)+"/entries?page="+page+"&size=1").getBody(); assertThat(r.get("totalElements").asText()).isEqualTo("3"); assertThat(r.get("totalPages").asInt()).isEqualTo(3); ids.add(r.get("items").get(0).get("id").asText());
        }
        assertThat(ids).containsExactly("20","10","2");
    }

    @Test void authenticationAppendOnlyAndFutureReportsRemainProtected() {
        var w=wallet("10",true); var a=goal(w,"A","10");
        for(String p:List.of("/api/v1/goals",path(a),path(a)+"/entries")) error(call("GET",p,null,null,null),401,"INVALID_TOKEN");
        error(call("POST","/api/v1/goals",goalInput(w,"B","1"),null,key()),401,"INVALID_TOKEN");
        error(call("POST",path(a)+"/entries",Map.of("type","ALLOCATE","amount","1"),null,key()),401,"INVALID_TOKEN");
        for(String p:List.of("/api/v1/voice/parse")) error(call("POST",p,null,token,null),415,"UNSUPPORTED_AUDIO_FORMAT");
        for(String method:List.of("PATCH","DELETE","GET")) error(request(method,path(a)+"/entries/1",null,token,null),403,"ACCESS_DENIED");
        error(request("DELETE",path(a),null,token,null),403,"ACCESS_DENIED");
        error(create(goalInput(w,"B","1"),null),400,"INVALID_REQUEST");
        error(entry(a,"ALLOCATE","1","invalid"),400,"INVALID_REQUEST");
    }

    @Test void idempotencyReplaysOriginalGoalAndEntrySnapshotsAfterChangesAndArchive() {
        var w=wallet("100",true); var body=goalInput(w," A ","100"); String k=key(); var a=create(body,k).getBody();
        assertThat(update(a,"Changed","200",0).getStatusCode().value()).isEqualTo(200);
        body.put("name","A"); assertThat(create(body,k.toUpperCase(Locale.ROOT)).getBody()).isEqualTo(a);
        body.put("targetAmount","200"); error(create(body,k),409,"IDEMPOTENCY_KEY_REUSED");
        String ek=key(); var e=entry(a,"ALLOCATE","50",ek).getBody();
        assertThat(entry(a,"RELEASE","50",key()).getStatusCode().value()).isEqualTo(201);
        assertThat(archive(a,1).getStatusCode().value()).isEqualTo(200);
        assertThat(entry(a,"ALLOCATE","50",ek).getBody()).isEqualTo(e);
        var explicitNull=new LinkedHashMap<String,Object>(); explicitNull.put("note",null); explicitNull.put("amount","50"); explicitNull.put("type","ALLOCATE");
        assertThat(call("POST",path(a)+"/entries",explicitNull,token,ek).getBody()).isEqualTo(e);
        error(entry(a,"ALLOCATE","51",ek),409,"IDEMPOTENCY_KEY_REUSED");
    }

    @Test void idempotencyIsOwnerAndOperationAndGoalScoped() {
        var w=wallet("100",true); String k=key(); var a=create(goalInput(w,"A","100"),k).getBody(); var b=goal(w,"B","100");
        error(entry(a,"ALLOCATE","1",k),409,"IDEMPOTENCY_KEY_REUSED");
        String ek=key(); assertThat(entry(a,"ALLOCATE","1",ek).getStatusCode().value()).isEqualTo(201);
        error(entry(b,"ALLOCATE","1",ek),409,"IDEMPOTENCY_KEY_REUSED");
        String other=account("other@example.test");
        var foreign=call("POST","/api/v1/wallets",Map.of("name","Other","kind","SAVINGS","openingBalance","100"),other,key()).getBody();
        assertThat(call("POST","/api/v1/goals",goalInput(foreign,"A","100"),other,k).getStatusCode().value()).isEqualTo(201);
    }

    @Test void rollbackAfterGoalInsertIncludesReservationAndRetrySucceeds() {
        var w=wallet("100",true); String k=key(); long keys=count("idempotency_requests");
        doThrow(new IllegalStateException("Injected test failure")).when(idempotencyTarget).complete(any(),eq(201),any());
        error(create(goalInput(w,"A","100"),k),500,"INTERNAL_ERROR");
        assertThat(count("savings_goals")).isZero(); assertThat(count("idempotency_requests")).isEqualTo(keys);
        reset(idempotencyTarget); assertThat(create(goalInput(w,"A","100"),k).getStatusCode().value()).isEqualTo(201);
    }

    @Test void rollbackAfterAllocationInsertRestoresAvailableAndRetrySucceeds() {
        var w=wallet("100",true); var a=goal(w,"A","100"); String k=key(); long keys=count("idempotency_requests");
        doThrow(new IllegalStateException("Injected test failure")).when(idempotencyTarget).complete(any(),eq(201),any());
        error(entry(a,"ALLOCATE","60",k),500,"INTERNAL_ERROR");
        assertThat(count("goal_entries")).isZero(); assertThat(count("idempotency_requests")).isEqualTo(keys); money(w,"100","0","100");
        reset(idempotencyTarget); assertThat(entry(a,"ALLOCATE","60",k).getStatusCode().value()).isEqualTo(201); money(w,"100","60","40");
    }

    @Test void concurrentSameKeyGoalCreationReturnsOneOriginalRow() throws Exception {
        var w=wallet("100",true); var body=goalInput(w,"A","100"); String k=key();
        var results=parallel(()->create(body,k),()->create(body,k));
        assertThat(results).allMatch(r->r.getStatusCode().value()==201); assertThat(results.get(0).getBody()).isEqualTo(results.get(1).getBody()); assertThat(count("savings_goals")).isEqualTo(1);
    }

    @Test void concurrentSameKeyEntryHasExactlyOneEffect() throws Exception {
        var w=wallet("100",true); var a=goal(w,"A","100"); String k=key();
        var results=parallel(()->entry(a,"ALLOCATE","60",k),()->entry(a,"ALLOCATE","60",k));
        assertThat(results).allMatch(r->r.getStatusCode().value()==201); assertThat(results.get(0).getBody()).isEqualTo(results.get(1).getBody()); assertThat(count("goal_entries")).isEqualTo(1); money(w,"100","60","40");
    }

    @Test void concurrentAllocationsAcrossGoalsCannotOverspendOneWallet() throws Exception {
        var w=wallet("100",true); var a=goal(w,"A","100"); var b=goal(w,"B","100");
        statuses(parallel(()->entry(a,"ALLOCATE","60",key()),()->entry(b,"ALLOCATE","60",key())),201,409);
        money(w,"100","60","40"); assertThat(count("goal_entries")).isEqualTo(1);
    }

    @Test void concurrentReleasesCannotOverdrawOneGoal() throws Exception {
        var w=wallet("100",true); var a=goal(w,"A","100"); allocated(a,"80");
        statuses(parallel(()->entry(a,"RELEASE","60",key()),()->entry(a,"RELEASE","60",key())),201,409);
        money(w,"100","20","80"); assertThat(detail(a).get("currentAmount").asText()).isEqualTo("20");
    }

    @Test void allocationAndExpenseUseTheSameWalletLock() throws Exception {
        var w=wallet("100",true); var a=goal(w,"A","100");
        statuses(parallel(()->entry(a,"ALLOCATE","60",key()),()->call("POST","/api/v1/transactions",transactionInput(w,"EXPENSE","60"),token,key())),201,409);
        var result=get("/api/v1/wallets/"+w.get("id").asText()).getBody(); assertThat(result.get("available").asText()).isEqualTo("40");
    }

    @Test void allocationAndTransferCannotSpendSameAvailable() throws Exception {
        var w=wallet("100",true); var dest=wallet("0",false); var a=goal(w,"A","100");
        var body=Map.of("sourceWalletId",w.get("id").asText(),"destinationWalletId",dest.get("id").asText(),"amount","60","occurredOn","2026-11-26");
        statuses(parallel(()->entry(a,"ALLOCATE","60",key()),()->call("POST","/api/v1/transfers",body,token,key())),201,409);
        assertThat(get("/api/v1/wallets/"+w.get("id").asText()).getBody().get("available").asText()).isEqualTo("40");
    }

    @Test void archiveRaceWithAllocationCannotLeaveAnArchivedGoalFunded() throws Exception {
        var w=wallet("100",true); var a=goal(w,"A","100");
        var results=parallel(()->archive(a,0),()->entry(a,"ALLOCATE","60",key()));
        var result=detail(a);
        if(result.get("archivedAt").isNull()) { statuses(results,409,201); assertThat(result.get("currentAmount").asText()).isEqualTo("60"); }
        else { statuses(results,200,409); assertThat(result.get("currentAmount").asText()).isEqualTo("0"); }
    }

    @Test void concurrentMetadataUpdatesRejectStaleVersion() throws Exception {
        var w=wallet("100",true); var a=goal(w,"A","100");
        statuses(parallel(()->update(a,"First","200",0),()->update(a,"Second","300",0)),200,409);
        assertThat(detail(a).get("version").asLong()).isEqualTo(1);
    }

    private void statuses(List<ResponseEntity<JsonNode>> results,int a,int b) {
        assertThat(results.stream().map(r->r.getStatusCode().value()).toList()).containsExactlyInAnyOrder(a,b);
    }

    @Test void rollbackAfterEntryInsertRestoresAllocationAndKeyThenRetrySucceeds() {
        var w=wallet("100",true); var a=goal(w,"A","100"); String k=key(); long keys=count("idempotency_requests");
        doThrow(new IllegalStateException("Injected entry failure")).when(idempotencyTarget).complete(any(),eq(201),any());
        error(entry(a,"ALLOCATE","60",k),500,"INTERNAL_ERROR");
        assertThat(count("goal_entries")).isZero(); assertThat(count("idempotency_requests")).isEqualTo(keys);
        money(w,"100","0","100");
        reset(idempotencyTarget); assertThat(entry(a,"ALLOCATE","60",k).getStatusCode().value()).isEqualTo(201);
        money(w,"100","60","40");
    }

    @Test void concurrentSameKeyCreatesOnlyOneGoalAndOneEntry() throws Exception {
        var w=wallet("100",true); var body=goalInput(w,"A","100"); String k=key();
        var pair=parallel(()->create(body,k),()->create(body,k)); statuses(pair,201,201);
        assertThat(pair.get(0).getBody()).isEqualTo(pair.get(1).getBody()); assertThat(count("savings_goals")).isEqualTo(1);
        var a=pair.get(0).getBody(); String ek=key();
        var entryPair=parallel(()->entry(a,"ALLOCATE","60",ek),()->entry(a,"ALLOCATE","60",ek)); statuses(entryPair,201,201);
        assertThat(entryPair.get(0).getBody()).isEqualTo(entryPair.get(1).getBody()); assertThat(count("goal_entries")).isEqualTo(1);
        money(w,"100","60","40");
    }

    @Test void concurrentSameKeyDifferentAmountsConflictWithoutSecondEntry() throws Exception {
        var w=wallet("100",true); var a=goal(w,"A","100"); String k=key();
        statuses(parallel(()->entry(a,"ALLOCATE","10",k),()->entry(a,"ALLOCATE","20",k)),201,409);
        assertThat(count("goal_entries")).isEqualTo(1);
    }

    @Test void creationAndCloseRaceKeepsEitherClosedWalletOrGoalWithoutPartialFailure() throws Exception {
        var w=wallet("0",true); var body=goalInput(w,"A","1");
        var pair=parallel(()->create(body,key()),()->close(w));
        assertThat(pair.get(1).getStatusCode().value()).isEqualTo(200);
        int created=pair.get(0).getStatusCode().value(); assertThat(created).isIn(201,409);
        assertThat(count("savings_goals")).isEqualTo(created==201?1:0);
        assertThat(get("/api/v1/wallets/"+w.get("id").asText()).getBody().get("closedAt").isNull()).isFalse();
    }

    @Test void deletingIncomeAndAllocatingCannotLeaveMoneyUnbacked() throws Exception {
        var w=wallet("0",true); var income=transaction(w,"INCOME","100"); var a=goal(w,"A","100");
        var pair=parallel(()->entry(a,"ALLOCATE","60",key()),()->call("DELETE","/api/v1/transactions/"+income.get("id").asText()+"?version=0",null,token,null));
        int allocation=pair.get(0).getStatusCode().value(); int deletion=pair.get(1).getStatusCode().value();
        assertThat(List.of(allocation,deletion)).isIn(List.of(201,409),List.of(409,204));
        money(w,allocation==201?"100":"0",allocation==201?"60":"0",allocation==201?"40":"0");
    }

    @Test void maximumInputAllocationIsExactAndCanBeReleasedEntirely() {
        var w=wallet("999999999999999",true); var a=goal(w,"A","1"); allocated(a,"999999999999999");
        money(w,"999999999999999","999999999999999","0");
        assertThat(detail(a).get("progressPercent").decimalValue()).isEqualByComparingTo("99999999999999900");
        assertThat(entry(a,"RELEASE","999999999999999",key()).getStatusCode().value()).isEqualTo(201);
        money(w,"999999999999999","0","999999999999999");
    }
    @Test void restorePreservesIdentityHistoryAndMoneyAndAllowsNewAllocation() {
        var w=wallet("100",true); var a=goal(w,"Original","200");
        allocated(a,"60"); assertThat(entry(a,"RELEASE","60",key()).getStatusCode().value()).isEqualTo(201);
        var archived=archive(a,0).getBody();
        var history=get(path(a)+"/entries").getBody(); long keys=count("idempotency_requests");
        var restored=restore(a,archived.get("version").asLong()); assertThat(restored.getStatusCode().value()).isEqualTo(200);
        var body=restored.getBody(); assertThat(body.get("archivedAt").isNull()).isTrue();
        for(String field:List.of("id","walletId","walletName","name","targetAmount","deadline","createdAt","currentAmount")) assertThat(body.get(field)).isEqualTo(a.get(field));
        assertThat(body.get("version").asLong()).isEqualTo(2); assertThat(body.get("currentAmount").asText()).isEqualTo("0");
        assertThat(get(path(a)+"/entries").getBody()).isEqualTo(history); assertThat(count("idempotency_requests")).isEqualTo(keys);
        money(w,"100","0","100"); assertThat(get("/api/v1/goals").getBody().get("items").size()).isEqualTo(1);
        allocated(a,"30"); money(w,"100","30","70");
        var noOp=restore(a,2); assertThat(noOp.getStatusCode().value()).isEqualTo(200); assertThat(noOp.getBody().get("version").asLong()).isEqualTo(2);
        assertThat(noOp.getBody().get("currentAmount").asText()).isEqualTo("30");
        error(restore(a,1),409,"STALE_RESOURCE");
    }

    @Test void restorePastDeadlineDoesNotRewriteItAndReturnsOverdue() {
        var w=wallet("0",true); var a=goal(w,"Past","100"); archive(a,0);
        clock.advance(Duration.ofDays(2)); token=login("owner@example.test");
        var restored=restore(a,1); assertThat(restored.getStatusCode().value()).isEqualTo(200);
        assertThat(restored.getBody().get("deadline")).isEqualTo(a.get("deadline"));
        assertThat(restored.getBody().get("status").asText()).isEqualTo("OVERDUE");
    }

    @Test void restoreRejectsForeignMissingUnauthenticatedAndClosedWallet() {
        var w=wallet("0",true); var a=goal(w,"A","100"); archive(a,0); String other=account("other@example.test");
        error(call("POST",path(a)+"/restore",Map.of("version",1),other,null),404,"RESOURCE_NOT_FOUND");
        error(call("POST","/api/v1/goals/9223372036854775807/restore",Map.of("version",1),token,null),404,"RESOURCE_NOT_FOUND");
        error(call("POST",path(a)+"/restore",Map.of("version",1),null,null),401,"INVALID_TOKEN");
        assertThat(close(w).getStatusCode().value()).isEqualTo(200);
        error(restore(a,1),409,"CONCURRENT_MODIFICATION"); assertThat(detail(a).get("archivedAt").isNull()).isFalse();
        assertThat(detail(a).get("version").asLong()).isEqualTo(1);
    }

    @Test void restoreRequiresStrictVersionAndRejectsUnknownFieldsAndQueries() {
        var w=wallet("0",true); var a=goal(w,"A","1"); archive(a,0);
        for(Object version:List.of("1",-1,1.5,true)) error(call("POST",path(a)+"/restore",Map.of("version",version),token,null),400,"INVALID_REQUEST");
        error(call("POST",path(a)+"/restore",Map.of(),token,null),400,"INVALID_REQUEST");
        error(call("POST",path(a)+"/restore",null,token,null),400,"INVALID_REQUEST");
        var nullVersion=new LinkedHashMap<String,Object>(); nullVersion.put("version",null);
        error(call("POST",path(a)+"/restore",nullVersion,token,null),400,"INVALID_REQUEST");
        for(String field:List.of("walletId","userId","deadline","archivedAt")) error(call("POST",path(a)+"/restore",Map.of("version",1,field,"1"),token,null),400,"INVALID_REQUEST");
        error(call("POST",path(a)+"/restore?extra=1",Map.of("version",1),token,null),400,"INVALID_REQUEST");
        error(call("POST",path(a)+"/restore","{\"version\":1,\"version\":2}",token,null),400,"INVALID_REQUEST");
        assertThat(detail(a).get("archivedAt").isNull()).isFalse();
    }

    @Test void simultaneousRestoreRequestsWithSameVersionPermitOneChange() throws Exception {
        var w=wallet("100",true); var a=goal(w,"A","100"); archive(a,0);
        statuses(parallel(()->restore(a,1),()->restore(a,1)),200,409);
        var current=detail(a); assertThat(current.get("version").asLong()).isEqualTo(2); assertThat(current.get("archivedAt").isNull()).isTrue();
        money(w,"100","0","100");
    }

    @Test void restoreAndAllocationRaceCannotAllocateWhileStillArchived() throws Exception {
        var w=wallet("100",true); var a=goal(w,"A","100"); archive(a,0);
        var results=parallel(()->restore(a,1),()->entry(a,"ALLOCATE","60",key()));
        assertThat(results.get(0).getStatusCode().value()).isEqualTo(200);
        int status=results.get(1).getStatusCode().value(); assertThat(status).isIn(201,409);
        assertThat(detail(a).get("archivedAt").isNull()).isTrue(); money(w,"100",status==201?"60":"0",status==201?"40":"100");
    }

    private ResponseEntity<JsonNode> restore(JsonNode goal,long version) { return call("POST",path(goal)+"/restore",Map.of("version",version),token,null); }
    private LocalDate today() { return LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh"))); }
    private String path(JsonNode goal) { return "/api/v1/goals/"+goal.get("id").asText(); }
    private Map<String,Object> goalInput(JsonNode w,String name,String target) {
        var body=new LinkedHashMap<String,Object>(); body.put("walletId",w.get("id").asText()); body.put("name",name); body.put("targetAmount",target); body.put("deadline",today().toString()); return body;
    }
    private Map<String,Object> updateInput(String name,String target,long version) {
        var body=new LinkedHashMap<String,Object>(); body.put("name",name); body.put("targetAmount",target); body.put("deadline",today().toString()); body.put("version",version); return body;
    }
    private JsonNode goal(JsonNode w,String name,String target) { var r=create(goalInput(w,name,target),key()); assertThat(r.getStatusCode().value()).isEqualTo(201); return r.getBody(); }
    private ResponseEntity<JsonNode> create(Object body,String k) { return call("POST","/api/v1/goals",body,token,k); }
    private JsonNode detail(JsonNode goal) { var r=get(path(goal)); assertThat(r.getStatusCode().value()).isEqualTo(200); return r.getBody(); }
    private ResponseEntity<JsonNode> update(JsonNode goal,String name,String target,long version) { return call("PATCH",path(goal),updateInput(name,target,version),token,null); }
    private ResponseEntity<JsonNode> archive(JsonNode goal,long version) { return call("POST",path(goal)+"/archive",Map.of("version",version),token,null); }
    private ResponseEntity<JsonNode> entry(JsonNode goal,String type,String amount,String k) { return call("POST",path(goal)+"/entries",Map.of("type",type,"amount",amount),token,k); }
    private void allocated(JsonNode goal,String amount) { assertThat(entry(goal,"ALLOCATE",amount,key()).getStatusCode().value()).isEqualTo(201); }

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
