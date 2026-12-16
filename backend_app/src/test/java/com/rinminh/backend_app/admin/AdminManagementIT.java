package com.rinminh.backend_app.admin;

import com.fasterxml.jackson.databind.*;
import com.rinminh.backend_app.admin.dto.request.*;
import com.rinminh.backend_app.admin.repository.*;
import com.rinminh.backend_app.admin.service.AdminStatusService;
import com.rinminh.backend_app.auth.dto.response.TokenResponse;
import com.rinminh.backend_app.auth.service.AuthSessionService;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.user.enums.UserStatus;
import com.rinminh.backend_app.user.service.UserAdminStatusService;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.util.AopTestUtils;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
@Import(AdminManagementIT.TimeConfig.class)
class AdminManagementIT {
    static final Instant NOW=Instant.parse("2026-12-12T05:00:00Z");
    static final Queue<Map<String,Object>> SAMPLES=new ConcurrentLinkedQueue<>();
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.0.36");
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",MYSQL::getJdbcUrl); r.add("spring.datasource.username",MYSQL::getUsername); r.add("spring.datasource.password",MYSQL::getPassword);
    }
    @TestConfiguration static class TimeConfig { @Bean @Primary Clock fixedClock() { return Clock.fixed(NOW,ZoneOffset.UTC); } }
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    @Autowired AdminStatusService statusService;
    @SpyBean AuthSessionService sessions;
    @SpyBean AdminAuditRepository audit;
    @SpyBean AdminQueryRepository queries;
    @SpyBean UserAdminStatusService userStatuses;
    Account admin;
    TokenResponse adminTokens;
    record Account(long id,String email) { }

    @BeforeEach void setup() {
        reset(AopTestUtils.getUltimateTargetObject(sessions),audit,queries,AopTestUtils.getUltimateTargetObject(userStatuses));
        http.getRestTemplate().setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        for(String table:List.of("admin_audit_logs","refresh_tokens","auth_sessions","wallets","users")) jdbc.update("DELETE FROM "+table);
        admin=account("ADMIN","Administrator",NOW); adminTokens=sessions.login(admin.id());
    }
    @AfterAll static void evidence() throws Exception {
        new ObjectMapper().writeValue(Path.of("target/admin-a03-a04-http-examples.json").toFile(),
                Map.of("source","AdminManagementIT actual HTTP/MySQL8.0.36", "adminContractVersion","1.0.0", "credentialsIncluded",false,"samples",SAMPLES));
    }
    Account account(String role,String name,Instant created) {
        String email=UUID.randomUUID()+"@example.test";
        jdbc.update("INSERT INTO users(email,password_hash,display_name,role,created_at,updated_at) VALUES (?,?,?,?,?,?)",email,
                passwords.encode("test-only-password"),name,role,LocalDateTime.ofInstant(created,ZoneOffset.UTC),LocalDateTime.ofInstant(created,ZoneOffset.UTC));
        return new Account(jdbc.queryForObject("SELECT id FROM users WHERE email=?",Long.class,email),email);
    }
    ResponseEntity<JsonNode> api(String method,String path,Object body,String token) {
        var headers=new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        if(token!=null) headers.setBearerAuth(token);
        var response=http.exchange(java.net.URI.create(http.getRootUri()+path),HttpMethod.valueOf(method),new HttpEntity<>(body,headers),JsonNode.class);
        if(path.startsWith("/api/v1/admin/")) {
            String template=path.split("\\?")[0].replaceFirst("/users/[^/]+","/users/{id}");
            SAMPLES.add(Map.of("method",method,"path",template,"status",response.getStatusCode().value(),"body",response.getBody(),
                    "traceHeader",Objects.toString(response.getHeaders().getFirst("X-Trace-Id"),"")));
        }
        return response;
    }
    JsonNode get(String path) {
        var response=api("GET",path,null,adminTokens.accessToken()); assertThat(response.getStatusCode().value()).isEqualTo(200); return response.getBody();
    }
    String userPath(Account a) { return "/api/v1/admin/users/"+a.id(); }
    Map<String,String> change(String version) { return Map.of("version",version,"reason","  Demo account review  "); }
    void error(ResponseEntity<JsonNode> response,int status,String code) {
        assertThat(response.getStatusCode().value()).isEqualTo(status); assertThat(response.getBody().get("code").asText()).isEqualTo(code);
        assertThat(response.getBody().get("traceId").asText()).isEqualTo(response.getHeaders().getFirst("X-Trace-Id"));
    }
    @Test void everyAdminEndpointRequiresBearerAndAdminRole() {
        var target=account("USER","Target",NOW); var ordinary=sessions.login(target.id());
        for(String path:List.of("/api/v1/admin/me","/api/v1/admin/dashboard","/api/v1/admin/users",userPath(target),"/api/v1/admin/audit-logs")) {
            error(api("GET",path,null,null),401,"INVALID_TOKEN"); error(api("GET",path,null,ordinary.accessToken()),403,"ACCESS_DENIED");
        }
        for(String action:List.of("lock","unlock")) {
            error(api("POST",userPath(target)+"/"+action,change("0"),null),401,"INVALID_TOKEN");
            error(api("POST",userPath(target)+"/"+action,change("0"),ordinary.accessToken()),403,"ACCESS_DENIED");
        }
    }
    @Test void profileDetailAndListExposeOnlyApprovedFieldsAndStringIdsVersions() {
        var target=account("USER","Visible",NOW);
        for(JsonNode item:List.of(get("/api/v1/admin/me"),get(userPath(target)))) {
            assertThat(item.fieldNames()).toIterable().containsExactlyInAnyOrder("id","displayName","email","role","status","version","createdAt","updatedAt");
            assertThat(item.get("id").isTextual()).isTrue(); assertThat(item.get("version").isTextual()).isTrue();
            assertThat(item.toString()).doesNotContain("password","token","balance","wallet");
        }
        assertThat(get("/api/v1/admin/me").get("role").asText()).isEqualTo("ADMIN");
        assertThat(get("/api/v1/admin/users").get("totalElements").asText()).isEqualTo("1");
        error(api("GET","/api/v1/admin/users/9223372036854775807",null,adminTokens.accessToken()),404,"RESOURCE_NOT_FOUND");
    }
    @Test void dashboardUsesVietnamDayBoundariesCurrentStatusAndExcludesAdmins() {
        Instant start=Instant.parse("2026-12-05T17:00:00Z");
        account("USER","Before",start.minusNanos(1000)); account("USER","At start",start);
        var locked=account("USER","At now",NOW); account("USER","Future",NOW.plusNanos(1000));
        account("ADMIN","Other administrator",start); jdbc.update("UPDATE users SET status='LOCKED' WHERE id=?",locked.id());
        var result=get("/api/v1/admin/dashboard");
        assertThat(result.get("totalUsers").asText()).isEqualTo("4"); assertThat(result.get("activeUsers").asText()).isEqualTo("3");
        assertThat(result.get("lockedUsers").asText()).isEqualTo("1"); assertThat(result.get("newUsersLast7Days").asText()).isEqualTo("2");
        assertThat(result.get("asOf").asText()).isEqualTo(NOW.toString());
    }
    @Test void bigintIdsAndVersionsRemainExactStringsBeyondJavascriptIntegerPrecision() {
        jdbc.update("INSERT INTO users(id,email,password_hash,display_name,version) VALUES (9007199254740993,'precision@example.test','test-only-hash','Precision',9007199254740993)");
        String path="/api/v1/admin/users/9007199254740993";
        var detail=get(path);
        assertThat(detail.get("id").asText()).isEqualTo("9007199254740993");
        assertThat(detail.get("version").asText()).isEqualTo("9007199254740993");
        var locked=api("POST",path+"/lock",change("9007199254740993"),adminTokens.accessToken());
        assertThat(locked.getStatusCode().value()).isEqualTo(200);
        assertThat(locked.getBody().get("version").asText()).isEqualTo("9007199254740994");
    }
    @Test void usersFilterLiteralWildcardsPaginationSortAndEmptyPages() {
        var first=account("USER","Same",NOW); var second=account("USER","Same",NOW);
        var special=account("USER","Literal 50%_!",NOW.minusSeconds(1));
        jdbc.update("UPDATE users SET status='LOCKED' WHERE id=?",special.id());
        var page=get("/api/v1/admin/users?size=1");
        assertThat(page.get("items").get(0).get("id").asText()).isEqualTo(Long.toString(second.id()));
        assertThat(page.get("totalElements").asText()).isEqualTo("3"); assertThat(page.get("totalPages").asInt()).isEqualTo(3);
        assertThat(get("/api/v1/admin/users?page=1&size=1").get("items").get(0).get("id").asText()).isEqualTo(Long.toString(first.id()));
        assertThat(get("/api/v1/admin/users?q="+URLEncoder.encode("%_!",StandardCharsets.UTF_8)).get("totalElements").asText()).isEqualTo("1");
        assertThat(get("/api/v1/admin/users?status=LOCKED").get("items").get(0).get("id").asText()).isEqualTo(Long.toString(special.id()));
        assertThat(get("/api/v1/admin/users?page=2147483647&size=100").get("items")).isEmpty();
        assertThat(get("/api/v1/admin/users?q=does-not-exist").get("totalPages").asInt()).isZero();
        assertThat(get("/api/v1/admin/users?q="+URLEncoder.encode("' OR 1=1 --",StandardCharsets.UTF_8)).get("items")).isEmpty();
    }
    @Test void emptyDashboardHasStringZeros() {
        var result=get("/api/v1/admin/dashboard");
        for(String field:List.of("totalUsers","activeUsers","lockedUsers","newUsersLast7Days")) assertThat(result.get(field).asText()).isEqualTo("0");
    }
    @Test void lockRevokesEverySessionAndUnlockNeverRevivesOldTokens() {
        var target=account("USER","Target",NOW); var first=sessions.login(target.id()); var second=sessions.login(target.id());
        var locked=api("POST",userPath(target)+"/lock",change("0"),adminTokens.accessToken());
        assertThat(locked.getStatusCode().value()).isEqualTo(200); assertThat(locked.getBody().get("version").asText()).isEqualTo("1");
        assertThat(locked.getBody().get("status").asText()).isEqualTo("LOCKED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM auth_sessions WHERE user_id=? AND revoked_at IS NULL",Integer.class,target.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT trace_id FROM admin_audit_logs",String.class)).isEqualTo(locked.getHeaders().getFirst("X-Trace-Id"));
        assertThat(jdbc.queryForObject("SELECT reason FROM admin_audit_logs",String.class)).isEqualTo("Demo account review");
        for(var tokens:List.of(first,second)) error(api("GET","/api/v1/me",null,tokens.accessToken()),401,"SESSION_REVOKED");
        error(api("POST","/api/v1/auth/login",Map.of("email",target.email(),"password","test-only-password"),null),401,"INVALID_CREDENTIALS");
        assertThat(api("POST","/api/v1/auth/refresh",Map.of("refreshToken",first.refreshToken()),null).getStatusCode().value()).isEqualTo(401);
        var unlocked=api("POST",userPath(target)+"/unlock",change("1"),adminTokens.accessToken());
        assertThat(unlocked.getStatusCode().value()).isEqualTo(200); assertThat(unlocked.getBody().get("version").asText()).isEqualTo("2");
        error(api("GET","/api/v1/me",null,first.accessToken()),401,"SESSION_REVOKED");
        error(api("POST","/api/v1/auth/refresh",Map.of("refreshToken",first.refreshToken()),null),401,"SESSION_REVOKED");
        assertThat(api("POST","/api/v1/auth/login",Map.of("email",target.email(),"password","test-only-password"),null).getStatusCode().value()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs",Integer.class)).isEqualTo(2);
    }
    @Test void staleSameStateSelfAndAdminMutationsAreRejectedWithoutExtraAudit() {
        var target=account("USER","Target",NOW); var otherAdmin=account("ADMIN","Other",NOW);
        error(api("POST",userPath(admin)+"/lock",change("0"),adminTokens.accessToken()),403,"ACCESS_DENIED");
        error(api("POST",userPath(otherAdmin)+"/unlock",change("0"),adminTokens.accessToken()),403,"ACCESS_DENIED");
        error(api("POST","/api/v1/admin/users/9223372036854775807/lock",change("0"),adminTokens.accessToken()),404,"RESOURCE_NOT_FOUND");
        assertThat(api("POST",userPath(target)+"/lock",change("0"),adminTokens.accessToken()).getStatusCode().value()).isEqualTo(200);
        error(api("POST",userPath(target)+"/unlock",change("0"),adminTokens.accessToken()),409,"CONCURRENT_MODIFICATION");
        error(api("POST",userPath(target)+"/lock",change("1"),adminTokens.accessToken()),409,"CONCURRENT_MODIFICATION");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs",Integer.class)).isEqualTo(1);
    }
    @Test void malformedQueriesBodiesAndUnsafeFieldsAre400AndDoNotWrite() {
        var target=account("USER","Target",NOW);
        for(String path:List.of("/api/v1/admin/me?userId=1","/api/v1/admin/users?page=0&page=1","/api/v1/admin/users?role=ADMIN",
                "/api/v1/admin/users?status=active","/api/v1/admin/users?size=101","/api/v1/admin/users?q=%20",
                "/api/v1/admin/users/-1","/api/v1/admin/users/9223372036854775808",
                "/api/v1/admin/audit-logs?action=DELETE","/api/v1/admin/audit-logs?from=2026-12-12T00:00:00Z&to=2026-12-12T00:00:00Z"))
            error(api("GET",path,null,adminTokens.accessToken()),400,"INVALID_REQUEST");
        for(Object body:List.of(Map.of("version",0,"reason","Review"),Map.of("version","0"),Map.of("version","0","reason"," "),
                Map.of("version","0","reason","a".repeat(501)),Map.of("version","0","reason","Review","role","ADMIN"),
                "{\"version\":\"0\",\"version\":\"1\",\"reason\":\"Review\"}"))
            error(api("POST",userPath(target)+"/lock",body,adminTokens.accessToken()),400,"INVALID_REQUEST");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs",Integer.class)).isZero();
    }
    @Test void auditFiltersNullBootstrapFieldsHalfOpenDatesAndStableSort() {
        var target=account("USER","Target",NOW);
        jdbc.update("INSERT INTO admin_audit_logs(actor_user_id,action,created_at) VALUES (?,'ADMIN_GRANTED',?)",admin.id(),LocalDateTime.ofInstant(NOW.minusSeconds(1),ZoneOffset.UTC));
        for(String action:List.of("USER_LOCKED","USER_UNLOCKED"))
            jdbc.update("INSERT INTO admin_audit_logs(actor_user_id,target_user_id,action,created_at) VALUES (?,?,?,?)",admin.id(),target.id(),action,LocalDateTime.ofInstant(NOW,ZoneOffset.UTC));
        var all=get("/api/v1/admin/audit-logs");
        assertThat(all.get("totalElements").asText()).isEqualTo("3"); assertThat(all.get("items").get(0).get("action").asText()).isEqualTo("USER_UNLOCKED");
        assertThat(all.get("items").get(2).get("targetUserId").isNull()).isTrue();
        var filtered=get("/api/v1/admin/audit-logs?actorId="+admin.id()+"&targetUserId="+target.id()+"&action=USER_LOCKED&from=2026-12-12T05:00:00Z&to=2026-12-12T05:00:01Z");
        assertThat(filtered.get("totalElements").asText()).isEqualTo("1");
        assertThat(get("/api/v1/admin/audit-logs?to=2026-12-12T05:00:00Z").get("totalElements").asText()).isEqualTo("1");
    }
    @Test void auditFailureRollsBackStatusVersionAndRevocation() {
        var target=account("USER","Target",NOW); var old=sessions.login(target.id());
        doThrow(new IllegalStateException("simulated audit failure")).when(audit).save(any());
        error(api("POST",userPath(target)+"/lock",change("0"),adminTokens.accessToken()),500,"INTERNAL_ERROR");
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id=?",String.class,target.id())).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT version FROM users WHERE id=?",Long.class,target.id())).isZero();
        assertThat(api("GET","/api/v1/me",null,old.accessToken()).getStatusCode().value()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs",Integer.class)).isZero();
    }
    @Test void revokeFailureAlsoRollsBackTheAccountChange() {
        var target=account("USER","Target",NOW); var old=sessions.login(target.id());
        AuthSessionService sessionSpy=AopTestUtils.getUltimateTargetObject(sessions);
        doAnswer(inv->{inv.callRealMethod(); throw new IllegalStateException("simulated revoke failure");}).when(sessionSpy).revokeAllForUser(target.id());
        error(api("POST",userPath(target)+"/lock",change("0"),adminTokens.accessToken()),500,"INTERNAL_ERROR");
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id=?",String.class,target.id())).isEqualTo("ACTIVE");
        assertThat(api("GET","/api/v1/me",null,old.accessToken()).getStatusCode().value()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs",Integer.class)).isZero();
    }
    @Test void twoAdminsSameVersionProduceOneChangeAndOneConflict() throws Exception {
        var target=account("USER","Target",NOW); var other=account("ADMIN","Other",NOW); var otherTokens=sessions.login(other.id());
        var pool=Executors.newFixedThreadPool(2); var start=new CountDownLatch(1);
        try {
            var a=pool.submit(()->{start.await(); return api("POST",userPath(target)+"/lock",change("0"),adminTokens.accessToken()).getStatusCode().value();});
            var b=pool.submit(()->{start.await(); return api("POST",userPath(target)+"/lock",change("0"),otherTokens.accessToken()).getStatusCode().value();});
            start.countDown(); assertThat(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs",Integer.class)).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }
    @Test void actualLockSerializesWithLoginAndRefresh() throws Exception {
        for(boolean refresh:List.of(false,true)) {
            UserAdminStatusService statusSpy=AopTestUtils.getUltimateTargetObject(userStatuses);
            reset(statusSpy);
            var target=account("USER","Target",NOW); var old=sessions.login(target.id());
            var locked=new CountDownLatch(1); var release=new CountDownLatch(1); var started=new CountDownLatch(1);
            doAnswer(inv->{var result=inv.callRealMethod(); locked.countDown(); if(!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("Test timeout"); return result;})
                    .when(statusSpy).change(eq(admin.id()),eq(target.id()),eq(0L),eq(UserStatus.LOCKED));
            var pool=Executors.newFixedThreadPool(2);
            try {
                var lock=pool.submit(()->api("POST",userPath(target)+"/lock",change("0"),adminTokens.accessToken()));
                assertThat(locked.await(5,TimeUnit.SECONDS)).isTrue();
                var attempt=pool.submit(()->{started.countDown(); return refresh
                        ?api("POST","/api/v1/auth/refresh",Map.of("refreshToken",old.refreshToken()),null)
                        :api("POST","/api/v1/auth/login",Map.of("email",target.email(),"password","test-only-password"),null);});
                assertThat(started.await(5,TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(()->attempt.get(200,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                release.countDown(); assertThat(lock.get(10,TimeUnit.SECONDS).getStatusCode().value()).isEqualTo(200);
                assertThat(attempt.get(10,TimeUnit.SECONDS).getStatusCode().value()).isEqualTo(401);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM auth_sessions WHERE user_id=? AND revoked_at IS NULL",Integer.class,target.id())).isZero();
            } finally { release.countDown(); pool.shutdownNow(); }
        }
    }
    @Test void userListIsOneRepeatableReadSnapshotAcrossConcurrentLock() throws Exception {
        var target=account("USER","Target",NOW); var paused=new CountDownLatch(1); var release=new CountDownLatch(1); var once=new AtomicBoolean();
        doAnswer(inv->{if(!once.getAndSet(true)) { paused.countDown(); if(!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("Test timeout"); } return inv.callRealMethod();})
                .when(queries).users(any(AdminUserQuery.class));
        var pool=Executors.newSingleThreadExecutor();
        try {
            var reader=pool.submit(()->get("/api/v1/admin/users?status=ACTIVE")); assertThat(paused.await(5,TimeUnit.SECONDS)).isTrue();
            assertThat(api("POST",userPath(target)+"/lock",change("0"),adminTokens.accessToken()).getStatusCode().value()).isEqualTo(200);
            release.countDown(); assertThat(reader.get(10,TimeUnit.SECONDS).get("totalElements").asText()).isEqualTo("1");
            assertThat(get("/api/v1/admin/users?status=ACTIVE").get("totalElements").asText()).isEqualTo("0");
        } finally { release.countDown(); pool.shutdownNow(); }
    }
    @Test void revokedActorSessionCannotMutateViaServiceEvenAfterEarlierAuthorization() {
        var target=account("USER","Target",NOW);
        assertThatThrownBy(()->statusService.change(new AuthenticatedUser(admin.id(),UUID.randomUUID().toString()),target.id(),new AdminStatusRequest("0","Review"),UserStatus.LOCKED)).isInstanceOf(ApiException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM users WHERE id=?",String.class,target.id())).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs",Integer.class)).isZero();
    }
    @Test void separateAdminSwaggerAndFrozenMobileContractArePublicAndPackaged() throws Exception {
        var page=http.getForEntity("/admin-swagger.html",String.class);
        assertThat(page.getStatusCode().value()).isEqualTo(200); assertThat(page.getBody()).contains("/admin-openapi.json","persistAuthorization: false");
        var actual=http.getForEntity("/admin-openapi.json",JsonNode.class);
        assertThat(actual.getStatusCode().value()).isEqualTo(200);
        assertThat(actual.getBody()).isEqualTo(json.readTree(Path.of("../contracts/admin/admin-openapi.json").toFile()));
        for(String asset:List.of("swagger-ui.css","swagger-ui-bundle.js","swagger-ui-standalone-preset.js"))
            assertThat(http.getForEntity("/swagger-ui/"+asset,String.class).getStatusCode().value()).isEqualTo(200);
        assertThat(http.getForObject("/openapi.json",JsonNode.class).get("info").get("version").asText()).isEqualTo("1.3.0");
    }
}
