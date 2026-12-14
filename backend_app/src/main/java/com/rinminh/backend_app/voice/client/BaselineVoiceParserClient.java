package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Groq STT -> frozen local classifier -> shared Java rules. No Groq LLM or silent fallback. */
public final class BaselineVoiceParserClient implements VoiceParserClient, AutoCloseable {
    private final GroqVoiceParserClient composer;
    private final GroqSpeechToTextClient speech;
    private final BaselineTextDraftParserClient baseline;
    private final PhoBertNoteClient note;

    public BaselineVoiceParserClient(ObjectMapper json, String key, String sttModel, long groqTimeout,
                                    String python, String script, String bundle, long baselineTimeout) {
        this(json, new GroqSpeechToTextClient(json, key, sttModel, groqTimeout), python, script, bundle, baselineTimeout);
    }
    // Caller-supplied STT transport for isolated HTTP tests; inference/rules remain real.
    BaselineVoiceParserClient(ObjectMapper json, GroqSpeechToTextClient speech, String python, String script, String bundle, long timeout) {
        this(json, speech, python, script, bundle, timeout, null);
    }

    BaselineVoiceParserClient(ObjectMapper json, GroqSpeechToTextClient speech, String python, String script,
                              String bundle, long timeout, PhoBertNoteClient.Options noteOptions) {
        this.speech = speech;
        try { this.baseline = new BaselineTextDraftParserClient(json, python, script, bundle, timeout); }
        catch (RuntimeException ex) { speech.close(); throw ex; }
        try { this.note = noteOptions == null ? null : new PhoBertNoteClient(json, python, noteOptions); }
        catch (RuntimeException ex) { baseline.close(); speech.close(); throw ex; }
        TextDraftParserClient text = note == null ? baseline
            : request -> note.enrich(request.transcript(), baseline.parse(request));
        this.composer = new GroqVoiceParserClient(json, speech, new RuleBasedTextDraftParserClient(json, text));
    }
    @Override public String parse(VoiceParserRequest request) throws Exception { return composer.parse(request); }
    @Override public void close() {
        if (note != null) note.close();
        baseline.close();
        speech.close();
    }
}
