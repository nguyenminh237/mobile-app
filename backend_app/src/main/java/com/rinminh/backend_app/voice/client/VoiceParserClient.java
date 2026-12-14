package com.rinminh.backend_app.voice.client;

/** Provider boundary. Return structured JSON matching ParsedVoice, never ledger commands. */
public interface VoiceParserClient {
    String parse(VoiceParserRequest request) throws Exception;
}
