package com.rinminh.backend_app.voice.client;

/** Default stub: no network calls, no fake transcript/READY. Tests replace only this interface. */
public class UnavailableVoiceParserClient implements VoiceParserClient {
    @Override public String parse(VoiceParserRequest request) { throw new VoiceUnavailableException(); }
    public static final class VoiceUnavailableException extends RuntimeException {
        public VoiceUnavailableException() { super("Voice provider is unavailable."); }
    }
}
