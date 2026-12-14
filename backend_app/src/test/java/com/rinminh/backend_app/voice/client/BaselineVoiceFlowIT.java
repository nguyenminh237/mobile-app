package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;

/** Real backend/MySQL/Python/rules; synthetic STT HTTP only. Never reads .env or dev DB. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
@Import(BaselineVoiceFlowIT.LocalProvider.class)
@EnabledIfSystemProperty(named="baseline.python",matches=".+")
class BaselineVoiceFlowIT {
    @Container static final MySQLContainer<?> MYSQL=new MySQLContainer<>("mysql:8.0.36");
    static final ObjectMapper JSON=new ObjectMapper();
    static final AtomicReference<String> TEXT=new AtomicReference<>("Ăn sáng 35 nghìn bằng BIDV");
    static final AtomicInteger CALLS=new AtomicInteger(), LLM_CALLS=new AtomicInteger(), MODE=new AtomicInteger();
    static final HttpServer STT=upstream();
    static GroqHttpTransport transport;
    static final List<Map<String,Object>> SAMPLES=new ArrayList<>();
    static final List<Map<String,Object>> SEMANTIC_PROBES=new ArrayList<>();
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",MYSQL::getJdbcUrl);r.add("spring.datasource.username",MYSQL::getUsername);r.add("spring.datasource.password",MYSQL::getPassword);
    }
    @TestConfiguration static class LocalProvider {
        @Bean @Primary BaselineVoiceParserClient baseline(ObjectMapper json) {
            transport=new GroqHttpTransport(json,"synthetic-test-only-key",2000,URI.create("http://127.0.0.1:"+STT.getAddress().getPort()+"/"),"whisper-large-v3");
            return new BaselineVoiceParserClient(json,new GroqSpeechToTextClient(transport,"whisper-large-v3"),
                BaselineTextDraftParserClientTest.python(),BaselineTextDraftParserClientTest.script(),BaselineTextDraftParserClientTest.bundle(),12000);
        }
    }
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    String token;
    @AfterAll static void finish() throws Exception {
        STT.stop(0);if(transport!=null)transport.close();
        JSON.writeValue(Path.of("target/baseline-http-examples.json").toFile(),Map.of("scope","REAL_HTTP_MYSQL_LOCAL_BASELINE_SYNTHETIC_STT_NO_LIVE_GROQ",
            "llm_calls",LLM_CALLS.get(),"samples",SAMPLES,"semantic_probes",SEMANTIC_PROBES));
    }
    @Test void fullDraftFlowAndExplicitConfirmationWithNoLlmCalls() throws Exception {
        http.getRestTemplate().setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        token=account();String bidv=wallet("BIDV"),mb=wallet("MB");
        long keys=count("idempotency_requests");
        var ready=parse(bidv,200);
        assertThat(ready.path("status").asText()).isEqualTo("READY");
        assertThat(ready.at("/transaction/amount").asText()).isEqualTo("35000");
        assertThat(ready.at("/transaction/walletId").asText()).isEqualTo(bidv);
        // Quality probe is reported separately from integration assertions: do not bless an incorrect label.
        TEXT.set("Ăn sáng");var shortUtterance=parse(bidv,200);
        SEMANTIC_PROBES.add(Map.of("transcript","Ăn sáng","expected_status","NEEDS_INPUT","expected_actionType","EXPENSE",
            "actual",shortUtterance,"correct",shortUtterance.path("actionType").asText().equals("EXPENSE")&&shortUtterance.path("status").asText().equals("NEEDS_INPUT")));
        TEXT.set("Mình vừa trả tiền ăn trưa, chưa nhớ bao nhiêu");var missing=parse(bidv,200);
        assertThat(missing.path("status").asText()).isEqualTo("NEEDS_INPUT");
        assertThat(missing.path("missingFields").toString()).contains("amount");
        TEXT.set("Đừng ghi khoản cà phê này");assertThat(parse(bidv,200).path("status").asText()).isEqualTo("UNSUPPORTED");
        TEXT.set("Chuyển 50 nghìn từ BIDV sang MB của mình");var transfer=parse(null,200);
        assertThat(transfer.path("actionType").asText()).isEqualTo("TRANSFER");
        assertThat(transfer.at("/transfer/sourceWalletId").asText()).isEqualTo(bidv);
        assertThat(transfer.at("/transfer/destinationWalletId").asText()).isEqualTo(mb);
        TEXT.set("");assertThat(parse(bidv,200).path("status").asText()).isEqualTo("NEEDS_INPUT");
        MODE.set(429);assertThat(parse(bidv,429).path("code").asText()).isEqualTo("RATE_LIMITED");MODE.set(0);
        assertThat(count("idempotency_requests")).isEqualTo(keys);
        for(String table:List.of("transactions","transfers","savings_goals","goal_entries"))assertThat(count(table)).as(table).isZero();
        assertThat(balance(bidv)).isEqualTo("300000");
        assertThat(LLM_CALLS.get()).isZero();
        int calls=CALLS.get();String ownerToken=token;token=null;parse(bidv,401);token=ownerToken;
        assertThat(CALLS.get()).isEqualTo(calls);
        token=account();String foreign=wallet("Other");token=ownerToken;parse(foreign,404);
        assertThat(CALLS.get()).isEqualTo(calls);
        // Only this explicit normal financial API request writes the confirmed draft.
        var transaction=ready.path("transaction");var body=new LinkedHashMap<String,Object>();
        for(String field:List.of("walletId","amount","categoryCode","occurredOn"))body.put(field,transaction.path(field).asText());
        body.put("type",ready.path("actionType").asText());body.put("source","VOICE");body.put("note",null);
        assertThat(post("/api/v1/transactions",body,true).getStatusCode().value()).isEqualTo(201);
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(balance(bidv)).isEqualTo("265000");
        assertThat(count("transfers")).isZero();
    }
    long count(String table){return jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Long.class);}
    String balance(String id){
        var h=new HttpHeaders();h.setBearerAuth(token);
        var response=http.exchange("/api/v1/wallets/"+id,HttpMethod.GET,new HttpEntity<>(h),JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);return response.getBody().path("balance").asText();
    }
    String account(){
        String email="baseline-"+UUID.randomUUID()+"@example.test";String password="TestOnly1234";
        var h=new HttpHeaders();h.setContentType(MediaType.APPLICATION_JSON);
        assertThat(http.postForEntity("/api/v1/auth/register",new HttpEntity<>(Map.of("email",email,"password",password,"displayName","Fixture"),h),JsonNode.class).getStatusCode().value()).isEqualTo(201);
        var response=http.postForEntity("/api/v1/auth/login",new HttpEntity<>(Map.of("email",email,"password",password),h),JsonNode.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);return response.getBody().path("accessToken").asText();
    }
    String wallet(String name){
        var response=post("/api/v1/wallets",Map.of("name",name,"kind","REGULAR","openingBalance","300000"),true);
        assertThat(response.getStatusCode().value()).isEqualTo(201);return response.getBody().path("id").asText();
    }
    ResponseEntity<JsonNode> post(String url,Object body,boolean idempotent){
        var h=new HttpHeaders();h.setContentType(MediaType.APPLICATION_JSON);h.setBearerAuth(token);
        if(idempotent)h.set("Idempotency-Key",UUID.randomUUID().toString());return http.postForEntity(url,new HttpEntity<>(body,h),JsonNode.class);
    }
    JsonNode parse(String hint,int expected)throws Exception{
        String boundary="baseline-"+UUID.randomUUID();var out=new java.io.ByteArrayOutputStream();
        out.writeBytes(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"fixture.wav\"\r\nContent-Type: audio/wav\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        var wave=ByteBuffer.allocate(32044).order(ByteOrder.LITTLE_ENDIAN);
        wave.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(32036).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));
        wave.putInt(16).putShort((short)1).putShort((short)1).putInt(16000).putInt(32000).putShort((short)2).putShort((short)16);
        wave.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(32000);out.writeBytes(wave.array());out.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
        if(hint!=null)out.writeBytes(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"walletId\"\r\n\r\n"+hint+"\r\n").getBytes(StandardCharsets.UTF_8));
        out.writeBytes(("--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8));
        var h=new HttpHeaders();if(token!=null)h.setBearerAuth(token);h.setContentType(MediaType.parseMediaType("multipart/form-data; boundary="+boundary));
        var r=http.postForEntity("/api/v1/voice/parse",new HttpEntity<>(out.toByteArray(),h),JsonNode.class);
        assertThat(r.getStatusCode().value()).as(r.getBody().toString()).isEqualTo(expected);
        SAMPLES.add(Map.of("status",expected,"body",r.getBody()));return r.getBody();
    }
    static HttpServer upstream(){
        try{
            var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/",x->{
                x.getRequestBody().readAllBytes();CALLS.incrementAndGet();
                if(!x.getRequestURI().getPath().equals("/audio/transcriptions"))LLM_CALLS.incrementAndGet();
                byte[] body=JSON.writeValueAsBytes(Map.of("text",TEXT.get()));int status=MODE.get()==429?429:200;
                x.getResponseHeaders().set("Content-Type","application/json");x.sendResponseHeaders(status,body.length);x.getResponseBody().write(body);x.close();
            });server.start();return server;
        }catch(Exception ex){throw new ExceptionInInitializerError(ex);}
    }
}
