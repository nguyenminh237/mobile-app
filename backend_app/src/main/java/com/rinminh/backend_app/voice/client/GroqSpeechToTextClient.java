package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static com.rinminh.backend_app.voice.client.GroqHttpTransport.failure;

/** Groq STT adapter. Receives audio only and returns the recognized transcript. */
public final class GroqSpeechToTextClient implements SpeechToTextClient, AutoCloseable {
    private final GroqHttpTransport transport;
    private final String sttModel;
    private final boolean ownsTransport;

    public GroqSpeechToTextClient(ObjectMapper json, String key, String model, long timeoutMillis) {
        this(new GroqHttpTransport(json,key,timeoutMillis,URI.create("https://api.groq.com/openai/v1/"),model),model,true);
    }
    GroqSpeechToTextClient(GroqHttpTransport transport, String model) { this(transport,model,false); }
    private GroqSpeechToTextClient(GroqHttpTransport transport, String model, boolean ownsTransport) {
        this.transport=transport; this.sttModel=model; this.ownsTransport=ownsTransport;
    }
    @Override public String transcribe(SpeechToTextRequest request) throws Exception {
        String boundary = "voice-" + UUID.randomUUID();
        var multipart = new ByteArrayOutputStream();
        part(multipart, boundary, "model", sttModel);
        part(multipart, boundary, "language", "vi");
        part(multipart, boundary, "response_format", "json");
        part(multipart, boundary, "temperature", "0");
        write(multipart, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\nContent-Type: audio/wav\r\n\r\n");
        multipart.writeBytes(request.audio()); write(multipart, "\r\n--" + boundary + "--\r\n");
        var stt = transport.send("audio/transcriptions", "multipart/form-data; boundary=" + boundary, multipart.toByteArray());
        JsonNode text = stt.get("text");
        if (text == null || !text.isTextual() || text.asText().codePointCount(0, text.asText().length()) > 4000)
            throw failure();
        String transcript = text.asText().strip();
        return transcript;
    }
    private static void part(ByteArrayOutputStream out, String boundary, String name, String value) {
        write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n");
    }
    private static void write(ByteArrayOutputStream out, String text) { out.writeBytes(text.getBytes(StandardCharsets.UTF_8)); }
    @Override public void close() { if (ownsTransport) transport.close(); }
}
