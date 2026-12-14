package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpTimeoutException;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;

/** Explicit local-runtime checks, enabled only when a pinned Python environment is supplied. */
@EnabledIfSystemProperty(named="baseline.python", matches=".+")
class BaselineTextDraftParserClientTest {
    final ObjectMapper json = new ObjectMapper();
    @TempDir Path temporary;
    static String python() { return System.getProperty("baseline.python"); }
    static String script() { return Path.of("../voice_pipeline/runtime/baseline_runtime.py").toAbsolutePath().normalize().toString(); }
    static String bundle() { return Path.of("../voice_pipeline/models/baseline-v1.0.0").toAbsolutePath().normalize().toString(); }
    TextDraftParserRequest request(String text) {
        return new TextDraftParserRequest(text, LocalDate.of(2026,12,13), "Asia/Ho_Chi_Minh", "1",
                List.of(new VoiceParserRequest.WalletOption("1","BIDV"),new VoiceParserRequest.WalletOption("2","MB")),
                List.of(new VoiceParserRequest.CategoryOption("FOOD","EXPENSE","Ăn uống")));
    }
    BaselineTextDraftParserClient fake(String code, long timeout) throws Exception {
        Path script = temporary.resolve(UUID.randomUUID()+".py");
        Files.writeString(script, "import sys,json,time,os\nif '--check' in sys.argv:\n print(json.dumps({'ready':True,'version':'baseline-v1.0.0'}))\nelse:\n"+code);
        return new BaselineTextDraftParserClient(json, python(), script.toString(), temporary.toString(), timeout);
    }
    @Test void realModelAndRulesProduceReadyFieldsAndNeverCallLlm() throws Exception {
        try (var baseline = new BaselineTextDraftParserClient(json,python(),script(),bundle(),12000)) {
            var parser = new RuleBasedTextDraftParserClient(json,baseline);
            var actual = json.readTree(parser.parse(request("Ăn sáng 35 nghìn bằng BIDV")));
            assertThat(actual.path("actionType").asText()).isEqualTo("EXPENSE");
            assertThat(actual.at("/transaction/amount").asText()).isEqualTo("35000");
            assertThat(actual.at("/transaction/categoryCode").asText()).isEqualTo("FOOD");
            assertThat(actual.at("/transaction/walletId").asText()).isEqualTo("1");
            assertThat(actual.at("/transaction/occurredOn").asText()).isEqualTo("2026-12-13");
            assertThat(actual.at("/transaction/note").isNull()).isTrue();
            var unsupported=json.readTree(parser.parse(request("Đừng ghi khoản cà phê này")));
            assertThat(unsupported.path("unsupported").asBoolean()).isTrue();
        }
    }
    @Test void timeoutKillsChildAndAllowsNextCall() throws Exception {
        Path pid = temporary.resolve("child.pid");
        String literal = json.writeValueAsString(pid.toString());
        try (var client = fake(" open("+literal+",'w').write(str(os.getpid()))\n time.sleep(60)\n", 800)) {
            assertThatThrownBy(()->client.parse(request("test"))).isInstanceOf(HttpTimeoutException.class);
            long number=Long.parseLong(Files.readString(pid));
            for(int i=0;i<30 && ProcessHandle.of(number).map(ProcessHandle::isAlive).orElse(false);i++) Thread.sleep(20);
            assertThat(ProcessHandle.of(number).map(ProcessHandle::isAlive).orElse(false)).isFalse();
        }
    }
    @Test void oversizedOutputAndFailedWorkerAreSanitized() throws Exception {
        for(String code:List.of(" print('x'*40000)\n", " sys.stderr.write('PRIVATE_TRANSCRIPT')\n sys.exit(3)\n")) {
            try(var client=fake(code,3000)) {
                assertThatThrownBy(()->client.parse(request("private text"))).hasMessage("Local baseline inference failed.");
            }
        }
    }
    @Test void interruptedInferenceCleansUpAndClosedClientRejectsNewWork() throws Exception {
        Path pid = temporary.resolve("interrupt.pid");
        String literal=json.writeValueAsString(pid.toString());
        var client=fake(" with open("+literal+"+'.tmp','w') as f: f.write(str(os.getpid()))\n os.replace("+literal+"+'.tmp',"+literal+")\n time.sleep(60)\n",10000);
        var task=new FutureTask<String>(()->client.parse(request("test")));
        Thread thread=new Thread(task); thread.start();
        for(int i=0;i<100 && !Files.exists(pid);i++) Thread.sleep(20);
        assertThat(Files.exists(pid)).isTrue();
        task.cancel(true); thread.join(2000); client.close();
        long number=Long.parseLong(Files.readString(pid));
        for(int i=0;i<30 && ProcessHandle.of(number).map(ProcessHandle::isAlive).orElse(false);i++) Thread.sleep(20);
        assertThat(thread.isAlive()).isFalse();
        assertThat(ProcessHandle.of(number).map(ProcessHandle::isAlive).orElse(false)).isFalse();
        assertThatThrownBy(()->client.parse(request("test"))).hasMessage("Local baseline inference failed.");
    }
    @Test void malformedJsonAndMissingRuntimeFailWithoutFallback() throws Exception {
        try(var client=fake(" print('not json')\n",3000)) {
            assertThatThrownBy(()->client.parse(request("test"))).isInstanceOf(Exception.class);
        }
        assertThatThrownBy(()->new BaselineTextDraftParserClient(json,python(),"missing.py",bundle(),3000)).hasMessageContaining("Baseline runtime unavailable");
    }
    @Test void providerSelectionUsesBaselineAndKeepsGroqAndStubAvailable() throws Exception {
        var configuration=new VoiceProviderConfiguration();
        try(var client=(BaselineVoiceParserClient)configuration.voiceParserClient(json,"baseline","synthetic-test-key","whisper-large-v3","unused",1000,python(),script(),bundle(),12000,
                false,"","","","cpu",60000,2500)) {
            assertThat(client).isNotNull();
        }
        assertThat(configuration.voiceParserClient(json,"stub","","","",1000,"","","",1000,
                false,"","","","cpu",60000,2500)).isInstanceOf(UnavailableVoiceParserClient.class);
        try(var client=(GroqVoiceParserClient)configuration.voiceParserClient(json,"groq","synthetic-test-key","whisper-large-v3","openai/gpt-oss-20b",1000,"","","",1000,
                false,"","","","cpu",60000,2500)) {
            assertThat(client).isNotNull();
        }
    }
}
