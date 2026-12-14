package com.rinminh.backend_app.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.rinminh.backend_app.admin.repository.AdminAuditRepository;
import com.rinminh.backend_app.admin.service.AdminBootstrapService;
import com.rinminh.backend_app.auth.service.AuthSessionService;
import com.rinminh.backend_app.auth.service.TokenSecrets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"test","admin-bootstrap"})
@Testcontainers
class AdminAccessIT {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.0.36");
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",MYSQL::getJdbcUrl); r.add("spring.datasource.username",MYSQL::getUsername); r.add("spring.datasource.password",MYSQL::getPassword);
    }
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;
    @Autowired AdminBootstrapService bootstrap;
    @Autowired AuthSessionService sessions;
    @Autowired PlatformTransactionManager transactions;
    @Autowired PasswordEncoder passwords;
    @SpyBean AdminAuditRepository audit;
    @BeforeEach void resetDatabase() {
        reset(audit);
        http.getRestTemplate().setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        for(String table:List.of("admin_audit_logs","refresh_tokens","auth_sessions","wallets","users")) jdbc.update("DELETE FROM "+table);
    }
    private long user() {
        String email=UUID.randomUUID()+"@example.test";
        jdbc.update("INSERT INTO users(email,password_hash,display_name) VALUES (?,?,?)",email,passwords.encode("test-only-password"),"Test");
        return jdbc.queryForObject("SELECT id FROM users WHERE email=?",Long.class,email);
    }
    private ResponseEntity<JsonNode> call(String path,Object body,String token) {
        var headers=new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        if(token!=null) headers.setBearerAuth(token);
        return http.exchange(path,body==null?HttpMethod.GET:HttpMethod.POST,new HttpEntity<>(body,headers),JsonNode.class);
    }
    @Test void publicRegistrationCannotSupplyRoleOrStatus() {
        for(String field:List.of("role","status")) {
            var body=new HashMap<String,Object>(Map.of("displayName","Test","email",UUID.randomUUID()+"@example.test","password","test-only-password"));
            body.put(field,field.equals("role")?"ADMIN":"ACTIVE");
            assertThat(call("/api/v1/auth/register",body,null).getStatusCode().value()).isEqualTo(400);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users",Integer.class)).isZero();
        var response=call("/api/v1/auth/register",Map.of("displayName","Test","email",UUID.randomUUID()+"@example.test","password","test-only-password"),null);
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT role FROM users",String.class)).isEqualTo("USER");
        assertThat(jdbc.queryForObject("SELECT status FROM users",String.class)).isEqualTo("ACTIVE");
    }
    @Test void demoIsExplicitReusableHasNoWalletAndNeverResetsPassword() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users",Integer.class)).isZero();
        assertThat(bootstrap.provision("admin.demo@dacn2.local","test-only-password")).isTrue();
        String hash=jdbc.queryForObject("SELECT password_hash FROM users",String.class);
        assertThat(passwords.matches("test-only-password",hash)).isTrue();
        assertThat(bootstrap.provision("admin.demo@dacn2.local","test-only-password")).isFalse();
        assertThatThrownBy(() -> bootstrap.provision("admin.demo@dacn2.local","other-test-password")).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM users",String.class)).isEqualTo(hash);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs",Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wallets",Integer.class)).isZero();
    }
    @Test void promotionRevokesOldSessionsAndNewLoginKeepsMobileProfileShape() {
        long id=user(); var old=sessions.login(id);
        String email=jdbc.queryForObject("SELECT email FROM users WHERE id=?",String.class,id);
        assertThat(bootstrap.provision(email,null)).isTrue();
        assertThat(call("/api/v1/me",null,old.accessToken()).getStatusCode().value()).isEqualTo(401);
        var fresh=sessions.login(id);
        var me=call("/api/v1/me",null,fresh.accessToken());
        assertThat(me.getStatusCode().value()).isEqualTo(200);
        assertThat(me.getBody().fieldNames()).toIterable().containsExactlyInAnyOrder("id","email","displayName","walletSetupRequired");
        // A02 has no production admin controller. Authorized unknown path is 404; USER is 403.
        long ordinary=user(); var ordinaryTokens=sessions.login(ordinary);
        assertThat(call("/api/v1/admin/not-implemented",null,ordinaryTokens.accessToken()).getStatusCode().value()).isEqualTo(403);
        jdbc.update("INSERT INTO wallets(user_id,name,kind,opening_balance) VALUES (?,'Other owner','REGULAR',0)",ordinary);
        String foreignWallet=jdbc.queryForObject("SELECT id FROM wallets WHERE user_id=?",String.class,ordinary);
        assertThat(call("/api/v1/wallets/"+foreignWallet,null,fresh.accessToken()).getStatusCode().value()).isEqualTo(404);
    }
    @Test void lockedStatusBlocksLoginRefreshAndExistingBearerEvenWithoutRevocationFixture() {
        long id=user(); var token=sessions.login(id);
        String email=jdbc.queryForObject("SELECT email FROM users WHERE id=?",String.class,id);
        jdbc.update("UPDATE users SET status='LOCKED',version=version+1 WHERE id=?",id);
        assertThat(call("/api/v1/auth/login",Map.of("email",email,"password","test-only-password"),null).getStatusCode().value()).isEqualTo(401);
        assertThat(call("/api/v1/auth/refresh",Map.of("refreshToken",token.refreshToken()),null).getStatusCode().value()).isEqualTo(401);
        assertThat(call("/api/v1/me",null,token.accessToken()).getStatusCode().value()).isEqualTo(401);
    }
    @Test void auditFailureRollsBackRoleAndSessionRevocation() {
        long id=user(); sessions.login(id);
        String email=jdbc.queryForObject("SELECT email FROM users WHERE id=?",String.class,id);
        doThrow(new IllegalStateException("simulated audit failure")).when(audit).save(any());
        assertThatThrownBy(() -> bootstrap.provision(email,null)).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE id=?",String.class,id)).isEqualTo("USER");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM auth_sessions WHERE revoked_at IS NOT NULL",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_audit_logs",Integer.class)).isZero();
    }
    @Test void lockSerializesWithConcurrentLoginAndRefresh() throws Exception {
        // A04 has no endpoint yet: this fixture directly applies the planned transaction/lock order.
        for(boolean refresh:List.of(false,true)) {
            long id=user(); var old=sessions.login(id);
            var pool=Executors.newSingleThreadExecutor(); var started=new CountDownLatch(1);
            try {
                var tx=new TransactionTemplate(transactions);
                Future<?>[] future=new Future<?>[1];
                tx.executeWithoutResult(status -> {
                    jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE",Long.class,id);
                    future[0]=pool.submit(() -> { started.countDown();
                        if(refresh) sessions.refresh(TokenSecrets.hash(old.refreshToken()),"test-ip"); else sessions.login(id);
                    });
                    try {
                        assertThat(started.await(5,TimeUnit.SECONDS)).isTrue();
                        assertThatThrownBy(() -> future[0].get(200,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                    } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new RuntimeException(e); }
                    jdbc.update("UPDATE users SET status='LOCKED',version=version+1 WHERE id=?",id);
                    sessions.revokeAllForUser(id);
                });
                assertThatThrownBy(() -> future[0].get(10,TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM auth_sessions WHERE user_id=? AND revoked_at IS NULL",Integer.class,id)).isZero();
            } finally { pool.shutdownNow(); }
        }
    }
}
