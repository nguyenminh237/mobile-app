package com.rinminh.backend_app.voice.client;

public record SpeechToTextRequest(byte[] audio, String mimeType) {
    @Override public String toString() { return "SpeechToTextRequest[content redacted]"; }
}
