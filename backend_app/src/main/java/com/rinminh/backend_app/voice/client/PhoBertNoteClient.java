package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One warm text-only worker per backend. Note inference is optional for each draft. */
final class PhoBertNoteClient implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(PhoBertNoteClient.class);
    private static final String VERSION = "phobert-note-pre-accent-v1";
    private static final int MAX_REPLY_BYTES = 4096;

    record Options(String script, String model, String segmenter, String device,
                   long startupMillis, long inferenceMillis) { }

    private final ObjectMapper json;
    private final Process process;
    private final BufferedInputStream replies;
    private final long inferenceMillis;
    private final ReentrantLock requestLock = new ReentrantLock();

    PhoBertNoteClient(ObjectMapper json, String python, Options options) {
        this.json = json;
        inferenceMillis = options.inferenceMillis();
        if (options.startupMillis() < 1 || options.startupMillis() > 120000
                || inferenceMillis < 1 || inferenceMillis > 10000
                || !List.of("cpu", "cuda").contains(options.device())) throw invalidConfiguration();
        try {
            var builder = BaselineTextDraftParserClient.localProcess(List.of(absolute(python), "-I", "-X", "utf8",
                absolute(options.script()), "--model", absolute(options.model()), "--segmenter",
                absolute(options.segmenter()), "--device", options.device()));
            // PyJNIus uses the running backend's Java installation for VnCoreNLP.
            builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
            process = builder.start();
        } catch (IOException ex) {
            throw invalidConfiguration();
        }
        replies = new BufferedInputStream(process.getInputStream());
        try {
            var ready = exchange(null, options.startupMillis());
            if (!ready.path("ready").asBoolean() || !VERSION.equals(ready.path("version").asText())) {
                throw invalidConfiguration();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            close();
            throw invalidConfiguration();
        } catch (Exception ex) {
            close();
            throw invalidConfiguration();
        }
    }

    String enrich(String transcript, String baseline) throws IOException, InterruptedException {
        var draft = (ObjectNode) json.readTree(baseline);
        String action = draft.path("actionType").asText();
        if ("UNKNOWN".equals(action)) return baseline;
        String suggestion = infer(transcript);
        if (!validNote(transcript, suggestion)) return baseline;
        String field = "TRANSFER".equals(action) ? "transfer" : "transaction";
        if (!(draft.path(field) instanceof ObjectNode payload)) return baseline;
        payload.put("note", suggestion);
        return json.writeValueAsString(draft);
    }

    private static boolean validNote(String transcript, String note) {
        return note != null && !note.isBlank() && note.codePointCount(0, note.length()) <= 255
            && transcript.contains(note);
    }

    private String infer(String transcript) throws InterruptedException {
        if (!process.isAlive() || !requestLock.tryLock()) return null;
        try {
            JsonNode response;
            try {
                response = exchange(json.writeValueAsBytes(Map.of("transcript", transcript)), inferenceMillis);
            } catch (InterruptedException ex) {
                close();
                throw ex;
            } catch (Exception ex) {
                close();
                LOG.warn("PhoBERT note worker stopped answering. Model suggestions are unavailable until backend restart.");
                return null;
            }
            JsonNode note = response.path("note");
            return note.isTextual() ? note.asText() : null;
        } finally {
            requestLock.unlock();
        }
    }

    private JsonNode exchange(byte[] request, long timeoutMillis) throws Exception {
        var task = new FutureTask<JsonNode>(() -> {
            if (request != null) {
                var input = process.getOutputStream();
                input.write(request);
                input.write('\n');
                input.flush();
            }
            var line = new ByteArrayOutputStream();
            for (int b; (b = replies.read()) != -1;) {
                if (b == '\n') {
                    JsonNode message = json.readTree(line.toByteArray());
                    if (message != null && message.isObject()) return message;
                    break;
                }
                if (line.size() == MAX_REPLY_BYTES) break;
                line.write(b);
            }
            throw new IOException("Invalid note worker response.");
        });
        Thread.ofVirtual().name("phobert-note-io").start(task);
        try {
            return task.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } finally {
            task.cancel(true);
        }
    }

    private static String absolute(String path) {
        return Path.of(path).toAbsolutePath().normalize().toString();
    }

    private static IllegalStateException invalidConfiguration() {
        return new IllegalStateException("PhoBERT note initialization failed. Check VOICE_NOTE paths, dependencies and device.");
    }

    @Override public void close() {
        process.destroyForcibly();
    }
}
