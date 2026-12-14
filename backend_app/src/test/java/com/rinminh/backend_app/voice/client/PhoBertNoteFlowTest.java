package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rinminh.backend_app.voice.service.VoiceDraftPolicy;
import com.sun.net.httpserver.HttpServer;
import jakarta.validation.Validation;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "baseline.python", matches = ".+")
class PhoBertNoteFlowTest {
    private final ObjectMapper json = new ObjectMapper();
    @TempDir Path temporary;

    @Test
    void configuredModelsPopulateAnOriginalNoteThroughVoicePolicy() throws Exception {
        var transcript = new AtomicReference<>("hôm qua trả tiền điện hết 270000");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audio/transcriptions", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                byte[] body = json.writeValueAsBytes(Map.of("text", transcript.get()));
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        try (var transport = new GroqHttpTransport(json, "fixture-only", 3000, uri, "whisper-large-v3");
             var validator = Validation.buildDefaultValidatorFactory();
             var client = client(transport)) {
            var request = new VoiceParserRequest(new byte[16], "audio/wav", LocalDate.of(2026, 12, 14),
                "Asia/Ho_Chi_Minh", null, List.of(new VoiceParserRequest.WalletOption("1", "MB"),
                    new VoiceParserRequest.WalletOption("2", "BIDV"), new VoiceParserRequest.WalletOption("3", "Tiền mặt")),
                List.of(new VoiceParserRequest.CategoryOption("BILLS", "EXPENSE", "Hóa đơn"),
                        new VoiceParserRequest.CategoryOption("FOOD", "EXPENSE", "Ăn uống"),
                        new VoiceParserRequest.CategoryOption("TRANSPORT", "EXPENSE", "Đi lại")));
            var policy = new VoiceDraftPolicy(json, validator.getValidator());
            var draft = json.valueToTree(policy.draft(client.parse(request), request));
            assertThat(draft.path("status").asText()).isEqualTo("NEEDS_INPUT");
            assertThat(draft.at("/transaction/amount").asText()).isEqualTo("270000");
            assertThat(draft.at("/transaction/walletId").isNull()).isTrue();
            assertThat(draft.at("/transaction/categoryCode").asText()).isEqualTo("BILLS");
            assertThat(draft.at("/transaction/occurredOn").asText()).isEqualTo("2026-12-13");
            assertThat(draft.at("/transaction/note").asText()).isEqualTo("trả tiền điện");

            transcript.set("Trả tiền phòng trọ tháng này hết 1 triệu 200");
            draft = json.valueToTree(policy.draft(client.parse(request), request));
            assertThat(draft.at("/transaction/amount").asText()).isEqualTo("1200000");
            assertThat(draft.at("/transaction/note").asText()).isEqualTo("Trả tiền phòng trọ");

            transcript.set("Mình chuyển từ Vĩ BIDV sang MB hết 200000 rồi.");
            draft = json.valueToTree(policy.draft(client.parse(request), request));
            assertThat(draft.path("status").asText()).isEqualTo("READY");
            assertThat(draft.at("/transfer/amount").asText()).isEqualTo("200000");
            assertThat(draft.at("/transfer/sourceWalletId").asText()).isEqualTo("2");
            assertThat(draft.at("/transfer/destinationWalletId").asText()).isEqualTo("1");
            assertThat(draft.at("/transfer/note").isNull()).isTrue();

            transcript.set("sáng nay ăn phở bằng tiền mặt hết 20k");
            draft = json.valueToTree(policy.draft(client.parse(request), request));
            assertThat(draft.path("status").asText()).isEqualTo("READY");
            assertThat(draft.at("/transaction/amount").asText()).isEqualTo("20000");
            assertThat(draft.at("/transaction/note").asText()).isEqualTo("ăn phở");

            for (String price : List.of("200000", "200.000.")) {
                transcript.set("hôm qua đi Grab hết " + price);
                draft = json.valueToTree(policy.draft(client.parse(request), request));
                assertThat(draft.path("status").asText()).isEqualTo("NEEDS_INPUT");
                assertThat(draft.path("missingFields").toString()).isEqualTo("[\"walletId\"]");
                assertThat(draft.at("/transaction/amount").asText()).isEqualTo("200000");
                assertThat(draft.at("/transaction/categoryCode").asText()).isEqualTo("TRANSPORT");
                var suggestedNote = draft.at("/transaction/note");
                if (price.equals("200000")) {
                    // The current model abstains on the user's exact transcript.
                    assertThat(suggestedNote.isNull()).isTrue();
                } else if (!suggestedNote.isNull()) {
                    assertThat(transcript.get()).contains(suggestedNote.asText());
                }
            }

            transcript.set("Đừng ghi tiền điện 270k bằng MB.");
            draft = json.valueToTree(policy.draft(client.parse(request), request));
            assertThat(draft.path("status").asText()).isEqualTo("UNSUPPORTED");
            assertThat(draft.path("transaction").isNull()).isTrue();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void noteTimeoutKeepsExistingDraftAndDisablesUnresponsiveWorker() throws Exception {
        Path worker = temporary.resolve("slow_note.py");
        Files.writeString(worker, """
            import json, sys, time
            print(json.dumps(dict(ready=True, version='phobert-note-pre-accent-v1')), flush=True)
            sys.stdin.readline()
            time.sleep(30)
            """);
        var options = new PhoBertNoteClient.Options(worker.toString(), ".", ".", "cpu", 5000, 300);
        String baseline = "{\"actionType\":\"EXPENSE\",\"unsupported\":false,\"transfer\":null,\"transaction\":{\"note\":null}}";
        try (var note = new PhoBertNoteClient(json, BaselineTextDraftParserClientTest.python(), options)) {
            assertThat(note.enrich("Ăn sáng", baseline)).isEqualTo(baseline);
            assertThat(note.enrich("Ăn trưa", baseline)).isEqualTo(baseline);
            assertThat(note.enrich("hôm qua trả tiền điện hết 270000", baseline)).isEqualTo(baseline);
        }
    }

    private BaselineVoiceParserClient client(GroqHttpTransport transport) {
        var root = Path.of("../voice_pipeline");
        var note = new PhoBertNoteClient.Options(root.resolve("runtime/phobert_note_runtime.py").toString(),
            root.resolve("models/phobert-note-pre-accent-v1").toString(),
            root.resolve("models/vncorenlp").toString(), "cpu", 60000, 2500);
        return new BaselineVoiceParserClient(json, new GroqSpeechToTextClient(transport, "whisper-large-v3"),
            BaselineTextDraftParserClientTest.python(), BaselineTextDraftParserClientTest.script(),
            BaselineTextDraftParserClientTest.bundle(), 12000, note);
    }
}
