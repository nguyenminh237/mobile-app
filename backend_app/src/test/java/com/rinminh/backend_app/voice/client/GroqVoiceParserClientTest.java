package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.*;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.voice.service.VoiceDraftPolicy;
import com.sun.net.httpserver.HttpServer;
import jakarta.validation.Validation;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.*;

class GroqVoiceParserClientTest {
    private final ObjectMapper json = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    private HttpServer server;
    private ExecutorService threads;
    private GroqVoiceParserClient client;
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private final List<String> auth = new CopyOnWriteArrayList<>();
    private final AtomicInteger sttStatus = new AtomicInteger(200), llmStatus = new AtomicInteger(200);
    private final AtomicReference<String> stt = new AtomicReference<>("{\"text\":\"Ăn trưa năm mươi nghìn\"}");
    private final AtomicReference<String> llm = new AtomicReference<>();
    private final AtomicLong delay = new AtomicLong();

    @BeforeEach void setup() throws Exception {
        llm.set(completion("stop", extraction()));
        threads = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); server.setExecutor(threads);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath(); paths.add(path);
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            auth.add(exchange.getRequestHeaders().getFirst("Authorization"));
            try {
                if (delay.get() > 0) Thread.sleep(delay.get());
                boolean audio = path.endsWith("transcriptions");
                byte[] data = (audio ? stt.get() : llm.get()).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(audio ? sttStatus.get() : llmStatus.get(), data.length);
                exchange.getResponseBody().write(data);
            } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            catch (java.io.IOException ignored) { /* Expected when the client cancels/limits a response. */ }
            finally { exchange.close(); }
        }); server.start(); client = client(2000);
    }
    @AfterEach void close() { client.close(); server.stop(0); threads.shutdownNow(); }
    private GroqVoiceParserClient client(long timeout) { return new GroqVoiceParserClient(json, "synthetic-test-key", "whisper-large-v3", "openai/gpt-oss-20b", timeout,
            URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/openai/v1/")); }
    private VoiceParserRequest request() { return new VoiceParserRequest("RIFF-synthetic".getBytes(StandardCharsets.UTF_8), "audio/wav", LocalDate.of(2026,11,28),
            "Asia/Ho_Chi_Minh", "1", List.of(new VoiceParserRequest.WalletOption("1", "BIDV")),
            List.of(new VoiceParserRequest.CategoryOption("FOOD", "EXPENSE", "Ăn uống"))); }
    private String extraction() { return "{\"actionType\":\"EXPENSE\",\"unsupported\":false,\"transaction\":{\"walletId\":null,\"amount\":\"50000\",\"categoryCode\":\"FOOD\",\"occurredOn\":\"2026-11-28\",\"note\":null},\"transfer\":null}"; }
    private String completion(String finish, String content) throws Exception { return json.writeValueAsString(Map.of("choices", List.of(Map.of("finish_reason", finish, "message", Map.of("content", content))))); }
    private ApiException gatewayError() {
        try (var gateway = new VoiceParserGateway(client, 3000, 1)) {
            return catchThrowableOfType(() -> gateway.parse(request()), ApiException.class);
        }
    }

    @Test void sendsVietnameseWavThenStrictJsonWithMinimalContextAndPreservesTranscript() throws Exception {
        String raw = client.parse(request());
        assertThat(paths).containsExactly("/openai/v1/audio/transcriptions", "/openai/v1/chat/completions");
        assertThat(auth).containsOnly("Bearer synthetic-test-key");
        assertThat(bodies.getFirst()).contains("name=\"file\"; filename=\"audio.wav\"", "audio/wav", "whisper-large-v3", "\r\nvi\r\n", "RIFF-synthetic");
        var payload = json.readTree(bodies.get(1));
        assertThat(payload.path("model").asText()).isEqualTo("openai/gpt-oss-20b");
        assertThat(payload.at("/response_format/json_schema/strict").asBoolean()).isTrue();
        assertThat(payload.at("/response_format/json_schema/schema/additionalProperties").asBoolean()).isFalse();
        var context = json.readTree(payload.at("/messages/1/content").asText());
        assertThat(context.path("transcript").asText()).isEqualTo("Ăn trưa năm mươi nghìn");
        assertThat(context.path("referenceDate").asText()).isEqualTo("2026-11-28");
        assertThat(context.toString()).doesNotContain("userId", "balance", "accessToken", "synthetic-test-key", "RIFF");
        try (var validators = Validation.buildDefaultValidatorFactory()) {
            var draft = new VoiceDraftPolicy(json, validators.getValidator()).draft(raw, request());
            assertThat(draft.status().name()).isEqualTo("READY");
            assertThat(draft.transaction().walletId()).isEqualTo("1");
            assertThat(draft.transcript()).isEqualTo("Ăn trưa năm mươi nghìn");
        }
    }
    @Test void emptyTranscriptSkipsLlmAndReturnsUnknown() throws Exception {
        stt.set("{\"text\":\"   \"}"); var result = json.readTree(client.parse(request()));
        assertThat(result.path("actionType").asText()).isEqualTo("UNKNOWN"); assertThat(paths).hasSize(1);
    }
    @Test void missingOrNonStringTranscriptFailsBeforeLlm() {
        for (String response : List.of("{}", "{\"text\":42}", "[]", "not json")) {
            stt.set(response); assertThat(gatewayError().code()).isEqualTo("AI_PROVIDER_ERROR");
        }
        assertThat(paths).allMatch(p -> p.endsWith("transcriptions"));
    }
    @Test void transcriptLengthBoundedBeforeLlm() { stt.set("{\"text\":\"" + "a".repeat(4001) + "\"}"); assertThat(gatewayError().code()).isEqualTo("AI_PROVIDER_ERROR"); assertThat(paths).hasSize(1); }
    @Test void sttUnauthorizedDoesNotLeakBodyOrRetryOrCallLlm() {
        sttStatus.set(401); stt.set("PRIVATE_UPSTREAM_SECRET"); var error = gatewayError();
        assertThat(error.status().value()).isEqualTo(502); assertThat(error.getMessage()).doesNotContain("PRIVATE", "synthetic-test-key"); assertThat(paths).hasSize(1);
    }
    @Test void upstreamRateLimitMaps429AtEitherStage() {
        sttStatus.set(429); var error = gatewayError(); assertThat(error.status().value()).isEqualTo(429); assertThat(error.retryAfter()).isEqualTo(5L);
        sttStatus.set(200); llmStatus.set(429); assertThat(gatewayError().code()).isEqualTo("RATE_LIMITED");
    }
    @Test void provider500MapsSafe502() { llmStatus.set(500); llm.set("PRIVATE_UPSTREAM_EXCEPTION"); assertThat(gatewayError().status().value()).isEqualTo(502); }
    @Test void truncatedRefusedOrMalformedCompletionRejected() throws Exception {
        for (String output : List.of(completion("length", extraction()), "{\"choices\":[]}", completion("stop", "```json\n{}\n```"),
                "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"refusal\":\"no\",\"content\":\"{}\"}}]}")) {
            llm.set(output); assertThat(gatewayError().code()).isEqualTo("AI_PROVIDER_ERROR");
        }
    }
    @Test void extractionCannotReplaceSttTranscript() throws Exception {
        llm.set(completion("stop", extraction().replace("\"unsupported\":false", "\"unsupported\":false,\"transcript\":\"forged\"")));
        assertThat(gatewayError().code()).isEqualTo("AI_PROVIDER_ERROR");
    }
    @Test void oversizedResponseIsCancelledAndMapped502() { stt.set(" ".repeat(140000)); assertThat(gatewayError().code()).isEqualTo("AI_PROVIDER_ERROR"); }
    @Test void redirectIsNotFollowed() { sttStatus.set(302); assertThat(gatewayError().code()).isEqualTo("AI_PROVIDER_ERROR"); assertThat(paths).hasSize(1); }
    @Test void transportDeadlineMaps504AndSkipsLlm() {
        client.close(); client = client(100); delay.set(600);
        assertThat(gatewayError().code()).isEqualTo("AI_TIMEOUT"); assertThat(paths).hasSizeLessThanOrEqualTo(1);
    }
    @Test void configurationSelectsStubByDefaultAndGroqExplicitly() {
        var runner = new ApplicationContextRunner().withUserConfiguration(VoiceProviderConfiguration.class).withBean(ObjectMapper.class, () -> json);
        runner.run(c -> assertThat(c.getBean(VoiceParserClient.class)).isInstanceOf(UnavailableVoiceParserClient.class));
        runner.withPropertyValues("app.voice.provider=groq", "app.voice.groq.api-key=synthetic-test-key")
                .run(c -> assertThat(c.getBean(VoiceParserClient.class)).isInstanceOf(GroqVoiceParserClient.class));
    }
    @Test void unknownProviderOrMissingKeyFailStartupWithoutEchoingSecret() {
        var configuration = new VoiceProviderConfiguration();
        assertThatThrownBy(() -> configuration.voiceParserClient(json,"pipeline","","x","y",1000,"","","",1000,
                false,"","","","cpu",60000,2500)).hasMessage("VOICE_PROVIDER must be stub, groq or baseline.");
        assertThatThrownBy(() -> configuration.voiceParserClient(json,"groq","","x","y",1000,"","","",1000,
                false,"","","","cpu",60000,2500)).hasMessageContaining("GROQ_API_KEY");
        assertThatThrownBy(() -> configuration.voiceParserClient(json,"groq","replace_local_key","x","y",1000,"","","",1000,
                false,"","","","cpu",60000,2500)).hasMessageNotContaining("replace_local_key");
    }
}
