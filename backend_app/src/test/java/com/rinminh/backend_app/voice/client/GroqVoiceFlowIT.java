package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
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

/** Actual Groq HTTP adapter with synthetic upstream HTTP; no Groq account/key/network. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
@Import(GroqVoiceFlowIT.LocalProvider.class)
class GroqVoiceFlowIT {
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");
    static final ObjectMapper JSON = new ObjectMapper();
    static final AtomicInteger MODE = new AtomicInteger(), CALLS = new AtomicInteger();
    static final HttpServer UPSTREAM = upstream();
    static final List<Map<String,Object>> SAMPLES = new ArrayList<>();
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", MYSQL::getJdbcUrl); r.add("spring.datasource.username", MYSQL::getUsername); r.add("spring.datasource.password", MYSQL::getPassword);
    }
    @TestConfiguration static class LocalProvider {
        @Bean @Primary GroqVoiceParserClient localGroq(ObjectMapper json) {
            return new GroqVoiceParserClient(json, "synthetic-local-test-key", "whisper-large-v3", "openai/gpt-oss-20b", 2000,
                    URI.create("http://127.0.0.1:" + UPSTREAM.getAddress().getPort() + "/"));
        }
    }
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;
    private String token;

    @AfterAll static void finish() throws Exception {
        UPSTREAM.stop(0);
        JSON.writeValue(Path.of("target/t10-groq-http-examples.json").toFile(), Map.of("contractVersion", "1.1.0", "tokensRedacted", true,
                "source", "GroqVoiceFlowIT: real backend HTTP/MySQL + actual adapter against synthetic upstream HTTP (not live Groq)", "samples", SAMPLES));
    }

    @Test void authenticatedAudioTraversesSttLlmPolicyAndOnlyReturnsDrafts() throws Exception {
        http.getRestTemplate().setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        var headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        var identity = Map.of("email", "groq-flow@example.test", "password", "TestOnly1234");
        assertThat(http.postForEntity("/api/v1/auth/register", new HttpEntity<>(Map.of("email", identity.get("email"), "password", identity.get("password"), "displayName", "Groq flow"), headers), JsonNode.class).getStatusCode().value()).isEqualTo(201);
        var login = http.postForEntity("/api/v1/auth/login", new HttpEntity<>(identity, headers), JsonNode.class);
        assertThat(login.getStatusCode().value()).isEqualTo(200); token = login.getBody().path("accessToken").asText();
        headers.setBearerAuth(token); headers.set("Idempotency-Key", UUID.randomUUID().toString());
        var wallet = http.postForEntity("/api/v1/wallets", new HttpEntity<>(Map.of("name", "BIDV", "kind", "REGULAR", "openingBalance", "300000"), headers), JsonNode.class);
        assertThat(wallet.getStatusCode().value()).isEqualTo(201); String id = wallet.getBody().path("id").asText();
        long keys = jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_requests", Long.class);

        var ready = parse(id, 200); assertThat(ready.path("status").asText()).isEqualTo("READY");
        assertThat(ready.path("transcript").asText()).isEqualTo("Ăn trưa năm mươi nghìn");
        assertThat(ready.at("/transaction/amount").asText()).isEqualTo("50000");
        assertThat(ready.at("/transaction/walletId").asText()).isEqualTo(id);
        var incomplete = parse(null, 200); assertThat(incomplete.path("status").asText()).isEqualTo("NEEDS_INPUT");
        assertThat(incomplete.path("missingFields").toString()).contains("walletId");

        MODE.set(1); var unknown = parse(id, 200); assertThat(unknown.path("actionType").asText()).isEqualTo("UNKNOWN");
        assertThat(unknown.path("status").asText()).isEqualTo("NEEDS_INPUT");
        MODE.set(2); assertThat(parse(id, 502).path("code").asText()).isEqualTo("AI_PROVIDER_ERROR");
        MODE.set(3); assertThat(parse(id, 429).path("code").asText()).isEqualTo("RATE_LIMITED");
        assertThat(CALLS.get()).isEqualTo(8); // 2+2+1(empty speech)+2(LLM failure)+1(STT429), no retry.

        for (String table : List.of("transactions", "transfers", "savings_goals", "goal_entries"))
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class)).as(table).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_requests", Long.class)).isEqualTo(keys);
        var balance = http.exchange("/api/v1/wallets/" + id, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
        assertThat(balance.getStatusCode().value()).isEqualTo(200); assertThat(balance.getBody().path("balance").asText()).isEqualTo("300000");
    }

    private JsonNode parse(String hint, int expected) throws Exception {
        String boundary = "groq-test-" + UUID.randomUUID(); var out = new java.io.ByteArrayOutputStream();
        out.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"fixture.wav\"\r\nContent-Type: audio/wav\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.writeBytes(wave()); out.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
        if (hint != null) out.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"walletId\"\r\n\r\n" + hint + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        var h = new HttpHeaders(); h.setBearerAuth(token); h.setContentType(MediaType.parseMediaType("multipart/form-data; boundary=" + boundary));
        var r = http.postForEntity("/api/v1/voice/parse", new HttpEntity<>(out.toByteArray(), h), JsonNode.class);
        assertThat(r.getStatusCode().value()).isEqualTo(expected);
        SAMPLES.add(Map.of("method", "post", "path", "/api/v1/voice/parse", "status", expected, "body", r.getBody()));
        return r.getBody();
    }
    private static byte[] wave() {
        var b = ByteBuffer.allocate(32044).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(32036).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));
        b.putInt(16).putShort((short)1).putShort((short)1).putInt(16000).putInt(32000).putShort((short)2).putShort((short)16);
        b.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(32000); return b.array();
    }
    private static HttpServer upstream() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", x -> {
                CALLS.incrementAndGet(); var bytes = x.getRequestBody().readAllBytes(); int mode = MODE.get();
                boolean audio = x.getRequestURI().getPath().endsWith("transcriptions");
                int status = mode == 3 ? 429 : mode == 2 && !audio ? 401 : 200;
                Object response;
                if (status != 200) response = Map.of("error", "synthetic private upstream error");
                else if (audio) response = Map.of("text", mode == 1 ? "" : "Ăn trưa năm mươi nghìn");
                else {
                    var request = JSON.readTree(bytes); var context = JSON.readTree(request.at("/messages/1/content").asText());
                    var fields = new LinkedHashMap<String,Object>(); fields.put("walletId", null); fields.put("amount", "50000"); fields.put("categoryCode", "FOOD"); fields.put("occurredOn", context.path("referenceDate").asText()); fields.put("note", "Ăn trưa");
                    var draft = new LinkedHashMap<String,Object>(); draft.put("actionType", "EXPENSE"); draft.put("transaction", fields); draft.put("transfer", null); draft.put("unsupported", false);
                    response = Map.of("choices", List.of(Map.of("finish_reason", "stop", "message", Map.of("content", JSON.writeValueAsString(draft)))));
                }
                byte[] body = JSON.writeValueAsBytes(response); x.getResponseHeaders().set("Content-Type", "application/json"); x.sendResponseHeaders(status, body.length); x.getResponseBody().write(body); x.close();
            }); server.start(); return server;
        } catch (java.io.IOException ex) { throw new ExceptionInInitializerError(ex); }
    }
}
