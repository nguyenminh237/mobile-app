package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class VoiceProviderConfiguration {
    @Bean
    VoiceParserClient voiceParserClient(ObjectMapper json,
            @Value("${app.voice.provider:stub}") String provider,
            @Value("${app.voice.groq.api-key:}") String key,
            @Value("${app.voice.groq.stt-model:whisper-large-v3}") String sttModel,
            @Value("${app.voice.groq.llm-model:openai/gpt-oss-20b}") String llmModel,
            @Value("${app.voice.groq.request-timeout-millis:12000}") long timeout,
            @Value("${app.voice.baseline.python:../voice_pipeline/.venv/Scripts/python.exe}") String python,
            @Value("${app.voice.baseline.script:../voice_pipeline/runtime/baseline_runtime.py}") String script,
            @Value("${app.voice.baseline.bundle:../voice_pipeline/models/baseline-v1.0.0}") String bundle,
            @Value("${app.voice.baseline.timeout-millis:12000}") long baselineTimeout,
            @Value("${app.voice.note.enabled:false}") boolean noteEnabled,
            @Value("${app.voice.note.script:../voice_pipeline/runtime/phobert_note_runtime.py}") String noteScript,
            @Value("${app.voice.note.model:../voice_pipeline/models/phobert-note-pre-accent-v1}") String noteModel,
            @Value("${app.voice.note.segmenter:../voice_pipeline/models/vncorenlp}") String noteSegmenter,
            @Value("${app.voice.note.device:cpu}") String noteDevice,
            @Value("${app.voice.note.startup-millis:60000}") long noteStartup,
            @Value("${app.voice.note.timeout-millis:2500}") long noteTimeout) {
        return switch (provider) {
            case "stub" -> new UnavailableVoiceParserClient();
            case "groq" -> new GroqVoiceParserClient(json, key, sttModel, llmModel, timeout);
            case "baseline" -> new BaselineVoiceParserClient(json, new GroqSpeechToTextClient(json, key, sttModel, timeout),
                python, script, bundle, baselineTimeout, noteEnabled
                    ? new PhoBertNoteClient.Options(noteScript, noteModel, noteSegmenter, noteDevice, noteStartup, noteTimeout)
                    : null);
            default -> throw new IllegalStateException("VOICE_PROVIDER must be stub, groq or baseline.");
        };
    }
}
