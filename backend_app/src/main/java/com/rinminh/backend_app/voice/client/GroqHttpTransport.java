package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/** Shared bounded HTTP transport; no STT/extraction orchestration or financial logic. */
final class GroqHttpTransport implements AutoCloseable {
    private static final int MAX_RESPONSE_BYTES = 131072;
    private final ObjectMapper json;
    private final String key;
    private final Duration timeout;
    private final URI base;
    private final HttpClient http;

    GroqHttpTransport(ObjectMapper json, String key, long timeoutMillis, URI base, String... models) {
        if (key == null || !key.matches("[!-~]{10,512}") || key.startsWith("replace_"))
            throw new IllegalStateException("Set a valid GROQ_API_KEY locally when VOICE_PROVIDER=groq.");
        if (timeoutMillis < 1 || timeoutMillis > 60000 || java.util.Arrays.stream(models).anyMatch(m -> !validModel(m)))
            throw new IllegalStateException("Invalid Groq model or request timeout configuration.");
        this.json=json; this.key=key; this.timeout=Duration.ofMillis(timeoutMillis); this.base=base;
        this.http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }
    static boolean validModel(String model) { return model != null && model.matches("[A-Za-z0-9][A-Za-z0-9._/-]{0,127}"); }
    static IllegalStateException failure() { return new IllegalStateException("Groq voice processing failed."); }
    @Override public void close() { http.shutdownNow(); }
    static final class RateLimitException extends RuntimeException { }

    JsonNode send(String path, String contentType, byte[] body) throws Exception {
        var request = HttpRequest.newBuilder(base.resolve(path)).timeout(timeout)
                .header("Authorization", "Bearer " + key).header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
        var response = http.send(request, info -> new LimitedBody());
        // No retries: avoid duplicate processing/cost. Never surface upstream body/headers/secrets.
        if (response.statusCode() == 429) throw new RateLimitException();
        if (response.statusCode() != 200) throw failure();
        var result = json.readTree(response.body());
        if (result == null || !result.isObject()) throw failure();
        return result;
    }

    /** Bound response allocation even when the server omits Content-Length. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private long bytes;
        public CompletionStage<byte[]> getBody() { return delegate.getBody(); }
        public void onSubscribe(Flow.Subscription subscription) { this.subscription = subscription; delegate.onSubscribe(subscription); }
        public void onNext(List<ByteBuffer> buffers) {
            for (var buffer : buffers) bytes += buffer.remaining();
            if (bytes > MAX_RESPONSE_BYTES) { subscription.cancel(); delegate.onError(failure()); }
            else delegate.onNext(buffers);
        }
        public void onError(Throwable error) { delegate.onError(error); }
        public void onComplete() { delegate.onComplete(); }
    }

}
