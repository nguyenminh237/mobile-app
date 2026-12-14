package com.rinminh.backend_app.voice.client;

/** Audio recognition only; no financial context or draft generation. */
@FunctionalInterface
public interface SpeechToTextClient {
    String transcribe(SpeechToTextRequest request) throws Exception;
}
