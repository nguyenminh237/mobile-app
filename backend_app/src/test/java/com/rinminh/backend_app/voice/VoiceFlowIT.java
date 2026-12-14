package com.rinminh.backend_app.voice;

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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"app.voice.timeout-millis=2000", "app.voice.max-concurrent-requests=2"})
@ActiveProfiles("test")
@Testcontainers
@Import(VoiceFlowIT.TimeConfig.class)
@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class VoiceFlowIT {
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
    @Autowired com.rinminh.backend_app.voice.service.VoiceService service;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @org.springframework.boot.test.mock.mockito.MockBean com.rinminh.backend_app.voice.client.VoiceParserClient client;
    private String token;
    private long owner;

    @BeforeEach void setup() {
        reset(client);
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
        new ObjectMapper().writeValue(Path.of("target/t10-http-examples.json").toFile(), Map.of(
                "contractVersion", "1.1.0", "tokensRedacted", true,
                "source", "VoiceFlowIT real HTTP on isolated MySQL 8.0.36", "samples", SAMPLES));
    }



    @Test void readyExpenseUsesOwnedHintAndMinimalContextAndNeverWritesMoney() throws Exception {
        var w=wallet("0",false); long keys=count("idempotency_requests");
        when(client.parse(any())).thenAnswer(invocation->{
            var context=invocation.<com.rinminh.backend_app.voice.client.VoiceParserRequest>getArgument(0);
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(context.wallets()).hasSize(1); assertThat(context.wallets().getFirst().id()).isEqualTo(w.get("id").asText());
            assertThat(context.referenceDate()).isEqualTo(LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh"))));
            assertThat(context.timezone()).isEqualTo("Asia/Ho_Chi_Minh"); assertThat(context.mimeType()).isEqualTo("audio/wav");
            assertThat(context.toString()).doesNotContain(w.get("name").asText(),"RIFF");
            return result("EXPENSE",draftTransaction(null,"50000","FOOD",today()),null,false);
        });
        var r=voice(w.get("id").asText()); assertThat(r.getStatusCode().value()).isEqualTo(200);
        var body=r.getBody(); assertThat(body.get("status").asText()).isEqualTo("READY"); assertThat(body.get("transaction").get("walletId").asText()).isEqualTo(w.get("id").asText());
        assertThat(body.get("transfer").isNull()).isTrue(); assertThat(body.get("missingFields").size()).isZero(); UUID.fromString(body.get("draftId").asText());
        assertThat(count("idempotency_requests")).isEqualTo(keys); noLedger(); money(w,"0","0","0"); // A complete draft is not a funds authorization.
        verify(client,times(1)).parse(any());
    }

    @Test void noHintNeverSelectsFirstWalletEvenWhenThereIsOnlyOne() throws Exception {
        wallet("100",false); when(client.parse(any())).thenReturn(result("INCOME",draftTransaction(null,"10","SALARY",today()),null,false));
        var body=voice(null).getBody(); assertThat(body.get("status").asText()).isEqualTo("NEEDS_INPUT");
        assertThat(body.get("transaction").get("walletId").isNull()).isTrue(); assertThat(body.get("missingFields").toString()).contains("walletId"); noLedger();
    }

    @Test void ambiguousTransferIgnoresWalletHintAndDoesNotBorrowTransactionShape() throws Exception {
        var a=wallet("100",false); wallet("0",true);
        when(client.parse(any())).thenReturn(result("TRANSFER",null,draftTransfer(null,null,"10",today()),false));
        var body=voice(a.get("id").asText()).getBody(); assertThat(body.get("status").asText()).isEqualTo("NEEDS_INPUT");
        assertThat(body.get("transaction").isNull()).isTrue(); assertThat(body.get("transfer").get("sourceWalletId").isNull()).isTrue();
        assertThat(body.get("missingFields").toString()).contains("sourceWalletId","destinationWalletId"); noLedger();
    }

    @Test void completeTransferIsOnlyOneReadyDraftAndRetainsBothOwnedWallets() throws Exception {
        var a=wallet("100",false); var b=wallet("0",true);
        when(client.parse(any())).thenReturn(result("TRANSFER",null,draftTransfer(a.get("id").asText(),b.get("id").asText(),"10",today()),false));
        var r=voice(null); assertThat(r.getStatusCode().value()).isEqualTo(200); assertThat(r.getBody().get("status").asText()).isEqualTo("READY");
        noLedger(); money(a,"100","0","100"); money(b,"0","0","0");
    }

    @Test void sameWalletOrForeignProviderIdsAreRemovedFromDraftAndRequireUserSelection() throws Exception {
        var a=wallet("100",false);
        when(client.parse(any())).thenReturn(result("TRANSFER",null,draftTransfer(a.get("id").asText(),a.get("id").asText(),"10",today()),false));
        var same=voice(null).getBody(); assertThat(same.get("status").asText()).isEqualTo("NEEDS_INPUT"); assertThat(same.get("transfer").get("destinationWalletId").isNull()).isTrue();
        when(client.parse(any())).thenReturn(result("EXPENSE",draftTransaction("9223372036854775807","10","FOOD",today()),null,false));
        var foreign=voice(null).getBody(); assertThat(foreign.get("transaction").get("walletId").isNull()).isTrue();
        assertThat(foreign.get("status").asText()).isEqualTo("NEEDS_INPUT"); assertThat(foreign.toString()).doesNotContain("9223372036854775807"); noLedger();
    }

    @Test void unknownNeverBecomesReadyAndUnsupportedRemainsExplicit() throws Exception {
        when(client.parse(any())).thenReturn(result("UNKNOWN",null,null,false));
        var body=voice(null).getBody(); assertThat(body.get("status").asText()).isEqualTo("NEEDS_INPUT");
        assertThat(body.get("transaction").isNull()).isTrue(); assertThat(body.get("transfer").isNull()).isTrue(); assertThat(body.get("missingFields").toString()).contains("actionType");
        when(client.parse(any())).thenReturn(result("UNKNOWN",null,null,true)); assertThat(voice(null).getBody().get("status").asText()).isEqualTo("UNSUPPORTED"); noLedger();
    }

    @Test void unknownInactiveOrWrongTypeCategoryAndFutureDateBecomeEditableMissingFields() throws Exception {
        var a=wallet("100",false);
        for(String category:List.of("NOT_FOUND","SALARY","FOOD")) {
            jdbc.update("UPDATE categories SET active=false WHERE code='FOOD'");
            when(client.parse(any())).thenReturn(result("EXPENSE",draftTransaction(a.get("id").asText(),"10",category,LocalDate.parse(today()).plusDays(1).toString()),null,false));
            var body=voice(null).getBody(); assertThat(body.get("status").asText()).isEqualTo("NEEDS_INPUT");
            assertThat(body.get("transaction").get("categoryCode").isNull()).isTrue(); assertThat(body.get("transaction").get("occurredOn").isNull()).isTrue();
            assertThat(body.get("missingFields").toString()).contains("categoryCode","occurredOn");
        }
        noLedger();
    }

    @Test void sparseTransactionPreservesAllNullableFieldsAndListsMissingWithoutInventingValues() throws Exception {
        when(client.parse(any())).thenReturn(result("EXPENSE",draftTransaction(null,null,null,null),null,false));
        var body=voice(null).getBody(); assertThat(body.get("status").asText()).isEqualTo("NEEDS_INPUT");
        assertThat(body.get("missingFields").size()).isEqualTo(4); assertThat(body.get("transaction").get("note").isNull()).isTrue(); noLedger();
    }

    @Test void invalidProviderJsonSchemaAndContradictoryShapesAreSafe502() throws Exception {
        var a=wallet("100",false);
        for(String raw:List.of("not JSON","null","{}","[]","{\"actionType\":\"UNKNOWN\",\"actionType\":\"EXPENSE\"}","x".repeat(32769),
                result("UNKNOWN",null,null,false).replace("\"unsupported\":false","\"unsupported\":\"false\""),
                result("EXPENSE",draftTransaction(a.get("id").asText(),"0","FOOD",today()),null,false),
                result("EXPENSE",draftTransaction(a.get("id").asText(),"10","FOOD","2026-02-30"),null,false),
                result("UNKNOWN",draftTransaction(null,null,null,null),null,false),
                result("EXPENSE",draftTransaction(null,null,null,null),draftTransfer(null,null,null,null),false))) {
            when(client.parse(any())).thenReturn(raw); var r=voice(null); error(r,502,"AI_PROVIDER_ERROR");
            assertThat(r.getBody().toString()).doesNotContain("not JSON","32769","java.","SELECT");
        }
        noLedger();
    }

    @Test void providerExceptionAndTimeoutAreControlledAndDoNotEchoProviderDetails() throws Exception {
        when(client.parse(any())).thenThrow(new IllegalStateException("PRIVATE_PROVIDER_SENTINEL"));
        var failure=voice(null); error(failure,502,"AI_PROVIDER_ERROR"); assertThat(failure.getBody().toString()).doesNotContain("PRIVATE_PROVIDER_SENTINEL");
        reset(client);
        when(client.parse(any())).thenAnswer(i->{Thread.sleep(5000);return result("UNKNOWN",null,null,false);});
        error(voice(null),504,"AI_TIMEOUT"); noLedger();
    }

    @Test void concurrencyBoundReturns429WithRetryAfterAndRecoversWhenCallsFinish() throws Exception {
        var entered=new CountDownLatch(2); var release=new CountDownLatch(1);
        when(client.parse(any())).thenAnswer(i->{entered.countDown(); if(!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException(); return result("UNKNOWN",null,null,false);});
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->voice(null)); var b=pool.submit(()->voice(null));
            try { assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue(); var blocked=voice(null); error(blocked,429,"RATE_LIMITED"); assertThat(blocked.getHeaders().getFirst("Retry-After")).isEqualTo("1"); }
            finally { release.countDown(); }
            assertThat(a.get(5,TimeUnit.SECONDS).getStatusCode().value()).isEqualTo(200); assertThat(b.get(5,TimeUnit.SECONDS).getStatusCode().value()).isEqualTo(200);
        }
        when(client.parse(any())).thenReturn(result("UNKNOWN",null,null,false)); assertThat(voice(null).getStatusCode().value()).isEqualTo(200); noLedger();
    }

    @Test void foreignMissingAndClosedHintAreRejectedBeforeCallingProvider() throws Exception {
        String other=account("other@example.test");
        var foreign=call("POST","/api/v1/wallets",Map.of("name","Foreign","kind","REGULAR","openingBalance","0"),other,key()).getBody();
        error(voice(foreign.get("id").asText()),404,"RESOURCE_NOT_FOUND"); error(voice("9223372036854775807"),404,"RESOURCE_NOT_FOUND");
        var own=wallet("0",false); assertThat(close(own).getStatusCode().value()).isEqualTo(200); error(voice(own.get("id").asText()),400,"INVALID_REQUEST");
        verifyNoInteractions(client); noLedger();
    }

    @Test void multipartInputAuthMimeDurationUnknownFieldsAndDuplicatePartsAreStrict() throws Exception {
        error(upload(List.of(audioPart(WaveFixtures.wave(100))),null,"/api/v1/voice/parse"),401,"INVALID_TOKEN");
        error(upload(List.of(),token,"/api/v1/voice/parse"),400,"INVALID_REQUEST");
        error(upload(List.of(audioPart(new byte[0])),token,"/api/v1/voice/parse"),400,"INVALID_REQUEST");
        error(upload(List.of(new Part("audio","fake.wav","audio/mpeg",WaveFixtures.wave(100))),token,"/api/v1/voice/parse"),415,"UNSUPPORTED_AUDIO_FORMAT");
        error(upload(List.of(audioPart("not wave".getBytes(java.nio.charset.StandardCharsets.UTF_8))),token,"/api/v1/voice/parse"),415,"UNSUPPORTED_AUDIO_FORMAT");
        error(upload(List.of(audioPart(WaveFixtures.wave(480001))),token,"/api/v1/voice/parse"),400,"INVALID_REQUEST");
        for(String field:List.of("userId","transcript","occurredOn","sourceWalletId")) error(upload(List.of(audioPart(WaveFixtures.wave(100)),field(field,"1")),token,"/api/v1/voice/parse"),400,"INVALID_REQUEST");
        error(upload(List.of(audioPart(WaveFixtures.wave(100)),audioPart(WaveFixtures.wave(100))),token,"/api/v1/voice/parse"),400,"INVALID_REQUEST");
        error(upload(List.of(audioPart(WaveFixtures.wave(100)),field("walletId","1"),field("walletId","2")),token,"/api/v1/voice/parse"),400,"INVALID_REQUEST");
        for(String id:List.of("","0","01","9223372036854775808")) error(voice(id),400,"INVALID_REQUEST");
        error(upload(List.of(audioPart(WaveFixtures.wave(100))),token,"/api/v1/voice/parse?walletId=1"),400,"INVALID_REQUEST");
        verifyNoInteractions(client); noLedger();
    }

    @Test void realMultipartFileAndRequestSizeLimitsReturn413ApiError() throws Exception {
        error(upload(List.of(audioPart(new byte[10*1024*1024+1])),token,"/api/v1/voice/parse"),413,"AUDIO_TOO_LARGE");
        error(upload(List.of(audioPart(new byte[11*1024*1024+1024])),token,"/api/v1/voice/parse"),413,"AUDIO_TOO_LARGE");
        verifyNoInteractions(client); noLedger();
    }

    @Test void serviceRejectsCallerTransactionAndCannotHoldFinancialLocksAcrossProvider() throws Exception {
        var w=wallet("10",false);
        assertThatThrownBy(()->new org.springframework.transaction.support.TransactionTemplate(transactions).execute(s->service.parse(owner,
                new org.springframework.mock.web.MockMultipartFile("audio","sample.wav","audio/wav",WaveFixtures.wave(100)),null)))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        var entered=new CountDownLatch(1); var release=new CountDownLatch(1);
        when(client.parse(any())).thenAnswer(i->{entered.countDown(); if(!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException(); return result("UNKNOWN",null,null,false);});
        try(var pool=Executors.newSingleThreadExecutor()) {
            var parsed=pool.submit(()->voice(w.get("id").asText()));
            try { assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue(); assertThat(call("PATCH","/api/v1/wallets/"+w.get("id").asText(),Map.of("name","Renamed while voice waits","version",0),token,null).getStatusCode().value()).isEqualTo(200); }
            finally { release.countDown(); }
            assertThat(parsed.get(5,TimeUnit.SECONDS).getStatusCode().value()).isEqualTo(200);
        }
        noLedger(); money(w,"10","0","10");
    }

    private String today() { return LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh"))).toString(); }

    @Test void filenamesTranscriptsAndProviderErrorsAreNotLogged(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        String raw=result("UNKNOWN",null,null,false).replace("Test-only transcript","PRIVATE_TRANSCRIPT_SENTINEL");
        when(client.parse(any())).thenReturn(raw);
        var response=upload(List.of(new Part("audio","PRIVATE_FILENAME_SENTINEL.wav","audio/wav",WaveFixtures.wave(100))),token,"/api/v1/voice/parse");
        assertThat(response.getStatusCode().value()).isEqualTo(200); assertThat(response.getBody().get("transcript").asText()).isEqualTo("PRIVATE_TRANSCRIPT_SENTINEL");
        reset(client); when(client.parse(any())).thenThrow(new IllegalStateException("PRIVATE_EXCEPTION_SENTINEL"));
        error(voice(null),502,"AI_PROVIDER_ERROR");
        assertThat(output.getAll()).doesNotContain("PRIVATE_TRANSCRIPT_SENTINEL","PRIVATE_FILENAME_SENTINEL","PRIVATE_EXCEPTION_SENTINEL");
        noLedger();
    }
    private Map<String,Object> draftTransaction(String wallet,String amount,String category,String date) {
        var body=new LinkedHashMap<String,Object>(); body.put("walletId",wallet); body.put("amount",amount); body.put("categoryCode",category); body.put("occurredOn",date); body.put("note",null); return body;
    }
    private Map<String,Object> draftTransfer(String source,String destination,String amount,String date) {
        var body=new LinkedHashMap<String,Object>(); body.put("sourceWalletId",source); body.put("destinationWalletId",destination); body.put("amount",amount); body.put("occurredOn",date); body.put("note",null); return body;
    }
    private String result(String action,Object transaction,Object transfer,boolean unsupported) {
        var body=new LinkedHashMap<String,Object>(); body.put("actionType",action); body.put("transcript","Test-only transcript"); body.put("transaction",transaction); body.put("transfer",transfer); body.put("unsupported",unsupported);
        try { return json.writeValueAsString(body); } catch(Exception ex) { throw new IllegalStateException(ex); }
    }
    private void noLedger() { for(String table:List.of("transactions","transfers","savings_goals","goal_entries")) assertThat(count(table)).as(table).isZero(); }
    private record Part(String name,String filename,String mime,byte[] bytes) { }
    private Part audioPart(byte[] bytes) { return new Part("audio","sample.wav","audio/wav",bytes); }
    private Part field(String name,String value) { return new Part(name,null,"text/plain",value.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    private ResponseEntity<JsonNode> voice(String hint) {
        List<Part> parts=new ArrayList<>(); parts.add(audioPart(WaveFixtures.wave(100))); if(hint!=null) parts.add(field("walletId",hint));
        return upload(parts,token,"/api/v1/voice/parse");
    }
    private ResponseEntity<JsonNode> upload(List<Part> parts,String bearer,String path) {
        String boundary="test-"+UUID.randomUUID(); var out=new java.io.ByteArrayOutputStream();
        for(var p:parts) {
            String header="--"+boundary+"\r\nContent-Disposition: form-data; name=\""+p.name()+"\""+(p.filename()==null?"":"; filename=\""+p.filename()+"\"")+"\r\nContent-Type: "+p.mime()+"\r\n\r\n";
            out.writeBytes(header.getBytes(java.nio.charset.StandardCharsets.UTF_8)); out.writeBytes(p.bytes()); out.writeBytes(new byte[]{13,10});
        }
        out.writeBytes(("--"+boundary+"--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var headers=new HttpHeaders(); headers.setContentType(MediaType.parseMediaType("multipart/form-data; boundary="+boundary)); if(bearer!=null) headers.setBearerAuth(bearer);
        var r=http.exchange(path,HttpMethod.POST,new HttpEntity<>(out.toByteArray(),headers),JsonNode.class);
        var sample=new LinkedHashMap<String,Object>();sample.put("method","post");sample.put("path","/api/v1/voice/parse");sample.put("status",r.getStatusCode().value());sample.put("body",r.getBody());SAMPLES.add(sample); return r;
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
