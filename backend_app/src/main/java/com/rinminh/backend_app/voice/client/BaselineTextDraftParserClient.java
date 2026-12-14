package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Bounded local inference subprocess. No shell, HTTP service, financial writes or corpus access. */
public final class BaselineTextDraftParserClient implements TextDraftParserClient, AutoCloseable {
    private final ObjectMapper json;
    private final Path python, script, bundle;
    private final long timeoutMillis;
    private final Set<Process> active = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public BaselineTextDraftParserClient(ObjectMapper json, String python, String script, String bundle, long timeoutMillis) {
        this.json = Objects.requireNonNull(json);
        this.python = Path.of(python).toAbsolutePath().normalize();
        this.script = Path.of(script).toAbsolutePath().normalize();
        this.bundle = Path.of(bundle).toAbsolutePath().normalize();
        if (!Files.isRegularFile(this.python) || !Files.isRegularFile(this.script) || !Files.isDirectory(this.bundle)
                || timeoutMillis < 1 || timeoutMillis > 60000) throw invalidConfiguration();
        this.timeoutMillis = timeoutMillis;
        try {
            var check = json.readTree(invoke(null));
            if (!check.path("ready").asBoolean() || !check.path("version").asText().equals("baseline-v1.0.0")) throw invalidConfiguration();
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            close(); throw invalidConfiguration();
        }
    }

    @Override public String parse(TextDraftParserRequest request) throws Exception {
        String text = request.transcript();
        if (text == null || text.codePointCount(0, text.length()) > 4000) throw failure();
        // No ID, wallets, categories, authentication or gold is sent to the classifier.
        String output = invoke(json.writeValueAsBytes(Map.of("transcript", text)));
        var value = json.readTree(output);
        if (value == null || !value.isObject() || value.size() != 4 || value.has("transcript")) throw failure();
        return output;
    }

    private String invoke(byte[] input) throws Exception {
        if (closed) throw failure();
        var command = new ArrayList<>(List.of(python.toString(), "-I", "-X", "utf8", script.toString(), "--bundle", bundle.toString()));
        if (input == null) command.add("--check");
        Process process = localProcess(command).start();
        active.add(process);
        if (closed) { process.destroyForcibly(); active.remove(process); throw failure(); }
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        var io = new FutureTask<byte[]>(() -> {
            try (var out = process.getOutputStream(); var in = process.getInputStream()) {
                if (input != null) out.write(input);
                out.close();
                byte[] bytes = in.readNBytes(32769);
                if (bytes.length > 32768) throw failure();
                return bytes;
            }
        });
        Thread reader = Thread.ofVirtual().name("baseline-inference-io").start(io);
        try {
            byte[] output = io.get(timeoutMillis, TimeUnit.MILLISECONDS);
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0 || !process.waitFor(remaining, TimeUnit.NANOSECONDS)) throw new TimeoutException();
            if (process.exitValue() != 0) throw failure();
            return new String(output, StandardCharsets.UTF_8);
        } catch (TimeoutException ex) {
            throw new HttpTimeoutException("Local baseline inference timed out.");
        } catch (ExecutionException ex) {
            throw failure();
        } finally {
            process.destroyForcibly(); io.cancel(true); reader.interrupt();
            try { process.getOutputStream().close(); process.getInputStream().close(); } catch (IOException ignored) { }
            active.remove(process);
        }
    }

    static ProcessBuilder localProcess(List<String> command) {
        var builder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD);
        // Inference never receives GROQ/DB/JWT credentials from the backend environment.
        var inherited = new HashMap<>(builder.environment());
        builder.environment().clear();
        for (String key : List.of("SystemRoot", "SYSTEMROOT", "WINDIR", "PATH", "TEMP", "TMP", "USERPROFILE", "LOCALAPPDATA")) {
            if (inherited.containsKey(key)) builder.environment().put(key, inherited.get(key));
        }
        for (String key : List.of("OMP_NUM_THREADS", "OPENBLAS_NUM_THREADS", "MKL_NUM_THREADS")) builder.environment().put(key, "1");
        return builder;
    }

    private static IllegalStateException invalidConfiguration() {
        return new IllegalStateException("Baseline runtime unavailable. Check BASELINE_PYTHON, BASELINE_SCRIPT, BASELINE_BUNDLE and the pinned runtime dependencies.");
    }
    private static IllegalStateException failure() { return new IllegalStateException("Local baseline inference failed."); }
    @Override public void close() { closed = true; active.forEach(Process::destroyForcibly); }
}
