package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rinminh.backend_app.voice.enums.DraftActionType;
import java.net.URI;
import java.util.Objects;
import static com.rinminh.backend_app.voice.client.GroqHttpTransport.failure;

/** Composes independently replaceable audio and text adapters. No financial writes. */
public final class GroqVoiceParserClient implements VoiceParserClient, AutoCloseable {
    private final ObjectMapper json;
    private final SpeechToTextClient speech;
    private final TextDraftParserClient text;
    private final GroqHttpTransport ownedTransport;

    public GroqVoiceParserClient(ObjectMapper json, String key, String sttModel, String llmModel, long timeoutMillis) {
        this(json,key,sttModel,llmModel,timeoutMillis,URI.create("https://api.groq.com/openai/v1/"));
    }
    // Local endpoint remains package-private for HTTP fake tests only.
    GroqVoiceParserClient(ObjectMapper json, String key, String sttModel, String llmModel, long timeoutMillis, URI base) {
        this.json=json;
        this.ownedTransport=new GroqHttpTransport(json,key,timeoutMillis,base,sttModel,llmModel);
        this.speech=new GroqSpeechToTextClient(ownedTransport,sttModel);
        try { this.text=new RuleBasedTextDraftParserClient(json,new GroqTextDraftParserClient(json,ownedTransport,llmModel)); }
        catch (RuntimeException ex) { ownedTransport.close(); throw ex; }
    }
    /** Injected adapters are caller-owned; permits changing either step independently. */
    public GroqVoiceParserClient(ObjectMapper json, SpeechToTextClient speech, TextDraftParserClient text) {
        this.json=Objects.requireNonNull(json); this.speech=Objects.requireNonNull(speech);
        this.text=Objects.requireNonNull(text); this.ownedTransport=null;
    }
    @Override public String parse(VoiceParserRequest request) throws Exception {
        String recognized=speech.transcribe(new SpeechToTextRequest(request.audio(),request.mimeType()));
        if (recognized==null || recognized.codePointCount(0,recognized.length())>4000) throw failure();
        String transcript=recognized.strip();
        if (transcript.isEmpty()) return json.writeValueAsString(new ParsedVoice(DraftActionType.UNKNOWN,transcript,null,null,false));
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        String extraction=text.parse(new TextDraftParserRequest(transcript,request.referenceDate(),request.timezone(),
                request.walletHint(),request.wallets(),request.categories()));
        if (extraction==null || extraction.length()>32768) throw failure();
        var result=json.readTree(extraction);
        if (!(result instanceof ObjectNode output) || output.has("transcript")) throw failure();
        output.put("transcript",transcript);
        return json.writeValueAsString(output);
    }
    @Override public void close() { if (ownedTransport!=null) ownedTransport.close(); }
}
