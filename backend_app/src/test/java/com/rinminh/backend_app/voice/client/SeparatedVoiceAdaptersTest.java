package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rinminh.backend_app.common.exception.ApiException;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;

class SeparatedVoiceAdaptersTest {
    private final ObjectMapper json = new ObjectMapper();
    private HttpServer server;
    private GroqHttpTransport transport;
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private static final String EXTRACTION = """
        {"actionType":"EXPENSE","unsupported":false,"transaction":{"walletId":null,"amount":"35000",
        "categoryCode":"FOOD","occurredOn":"2026-12-08","note":null},"transfer":null}
        """;

    @BeforeEach void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String response = exchange.getRequestURI().getPath().endsWith("transcriptions") ? "{\"text\":\"Ăn sáng 35k\"}"
                    : json.writeValueAsString(java.util.Map.of("choices", List.of(java.util.Map.of("finish_reason","stop",
                            "message",java.util.Map.of("content",EXTRACTION)))));
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.start();
        transport = new GroqHttpTransport(json, "synthetic-test-key", 2000,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/openai/v1/"), "stt-model", "text-model");
    }
    @AfterEach void close() { transport.close(); server.stop(0); }

    private VoiceParserRequest audioRequest() {
        return new VoiceParserRequest("AUDIO_ONLY_MARKER".getBytes(StandardCharsets.UTF_8),"audio/wav",LocalDate.of(2026,12,8),
                "Asia/Ho_Chi_Minh","101",List.of(new VoiceParserRequest.WalletOption("101","Tiền mặt")),
                List.of(new VoiceParserRequest.CategoryOption("FOOD","EXPENSE","Ăn uống")));
    }
    private TextDraftParserRequest textRequest() {
        var a=audioRequest();
        return new TextDraftParserRequest("Ăn sáng 35k",a.referenceDate(),a.timezone(),a.walletHint(),a.wallets(),a.categories());
    }

    @Test void sttRunsAloneWithoutWalletContextOrLlmCall() throws Exception {
        var client = new GroqSpeechToTextClient(transport,"stt-model");
        assertThat(client.transcribe(new SpeechToTextRequest(audioRequest().audio(),"audio/wav"))).isEqualTo("Ăn sáng 35k");
        assertThat(paths).containsExactly("/openai/v1/audio/transcriptions");
        assertThat(bodies.getFirst()).contains("AUDIO_ONLY_MARKER").doesNotContain("walletHint","referenceDate","Tiền mặt");
    }
    @Test void textParserRunsAloneWithContextAndNeverReceivesAudio() throws Exception {
        var client = new GroqTextDraftParserClient(json,transport,"text-model");
        var result=json.readTree(client.parse(textRequest()));
        assertThat(paths).containsExactly("/openai/v1/chat/completions");
        assertThat(result.has("transcript")).isFalse();
        var context=json.readTree(json.readTree(bodies.getFirst()).at("/messages/1/content").asText());
        assertThat(context.path("transcript").asText()).isEqualTo("Ăn sáng 35k");
        assertThat(context.path("walletHint").asText()).isEqualTo("101");
        assertThat(bodies.getFirst()).doesNotContain("AUDIO_ONLY_MARKER","audio/wav");
    }
    @Test void textStepCanBeReplacedWhileKeepingGroqStt() throws Exception {
        var captured=new AtomicReference<TextDraftParserRequest>();
        var client=new GroqVoiceParserClient(json,new GroqSpeechToTextClient(transport,"stt-model"),r->{captured.set(r);return EXTRACTION;});
        var result=json.readTree(client.parse(audioRequest()));
        assertThat(paths).containsExactly("/openai/v1/audio/transcriptions");
        assertThat(captured.get().transcript()).isEqualTo("Ăn sáng 35k");
        assertThat(captured.get().wallets()).isEqualTo(audioRequest().wallets());
        assertThat(result.path("transcript").asText()).isEqualTo("Ăn sáng 35k");
    }
    @Test void sttStepCanBeReplacedWhileKeepingGroqTextParser() throws Exception {
        var client=new GroqVoiceParserClient(json,r->"  Ăn sáng 35k  ",new GroqTextDraftParserClient(json,transport,"text-model"));
        assertThat(json.readTree(client.parse(audioRequest())).path("transcript").asText()).isEqualTo("Ăn sáng 35k");
        assertThat(paths).containsExactly("/openai/v1/chat/completions");
    }
    @Test void emptySpeechDoesNotInvokeTextStep() throws Exception {
        var calls=new AtomicInteger();
        var client=new GroqVoiceParserClient(json,r->"  ",r->{calls.incrementAndGet();return EXTRACTION;});
        var result=json.readTree(client.parse(audioRequest()));
        assertThat(result.path("actionType").asText()).isEqualTo("UNKNOWN");
        assertThat(result.path("unsupported").asBoolean()).isFalse();
        assertThat(calls.get()).isZero();
    }
    @Test void directEmptyTextReturnsUnknownWithoutUpstreamCall() throws Exception {
        var a=textRequest();
        var client=new GroqTextDraftParserClient(json,transport,"text-model");
        var result=json.readTree(client.parse(new TextDraftParserRequest("  ",a.referenceDate(),a.timezone(),a.walletHint(),a.wallets(),a.categories())));
        assertThat(result.path("actionType").asText()).isEqualTo("UNKNOWN");
        assertThat(result.path("transaction").isNull()).isTrue();
        assertThat(paths).isEmpty();
    }
    @Test void invalidTranscriptIsRejectedBeforeTextStep() {
        var calls=new AtomicInteger();
        for (String bad : new String[]{null,"x".repeat(4001)}) {
            var client=new GroqVoiceParserClient(json,r->bad,r->{calls.incrementAndGet();return EXTRACTION;});
            assertThatThrownBy(()->client.parse(audioRequest())).isInstanceOf(IllegalStateException.class);
        }
        assertThat(calls.get()).isZero();
    }
    @Test void injectedTextParserCannotReplaceTranscript() {
        var client=new GroqVoiceParserClient(json,r->"actual text",r->"{\"transcript\":\"forged\"}");
        assertThatThrownBy(()->client.parse(audioRequest())).isInstanceOf(IllegalStateException.class);
    }
    @Test void gatewayDeadlineCancelsTextStepAfterStt() throws Exception {
        var interrupted=new CountDownLatch(1);
        var client=new GroqVoiceParserClient(json,r->"recognized text",r->{
            try { Thread.sleep(5000); } catch (InterruptedException ex) { interrupted.countDown();throw ex; }
            return EXTRACTION;
        });
        try (var gateway=new VoiceParserGateway(client,200,1)) {
            var error=catchThrowableOfType(()->gateway.parse(audioRequest()),ApiException.class);
            assertThat(error.code()).isEqualTo("AI_TIMEOUT");
            assertThat(interrupted.await(2,TimeUnit.SECONDS)).isTrue();
        }
    }
    @Test void textAndAudioRequestsDoNotExposePayloadInToString() {
        assertThat(textRequest().toString()).isEqualTo("TextDraftParserRequest[content redacted]");
        assertThat(new SpeechToTextRequest(audioRequest().audio(),"audio/wav").toString()).isEqualTo("SpeechToTextRequest[content redacted]");
        assertThat(java.util.Arrays.stream(TextDraftParserRequest.class.getRecordComponents()).map(c->c.getName()))
                .doesNotContain("audio","owner","balance","key");
    }
}
