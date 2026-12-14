package com.rinminh.backend_app.voice.client;

import com.rinminh.backend_app.common.exception.ApiException;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

@Component
public class VoiceParserGateway implements AutoCloseable {
    private final VoiceParserClient client;
    private final long timeoutMillis;
    private final ThreadPoolExecutor executor;
    public VoiceParserGateway(VoiceParserClient client,
            @Value("${app.voice.timeout-millis:10000}") long timeoutMillis,
            @Value("${app.voice.max-concurrent-requests:2}") int concurrent) {
        if (timeoutMillis < 1 || timeoutMillis > 60000 || concurrent < 1 || concurrent > 16) throw new IllegalStateException("Invalid voice limits.");
        this.client = client; this.timeoutMillis = timeoutMillis;
        executor = new ThreadPoolExecutor(concurrent, concurrent, 0, TimeUnit.MILLISECONDS, new SynchronousQueue<>(), task -> {
            var thread = new Thread(task, "voice-parser"); thread.setDaemon(true); return thread;
        }, new ThreadPoolExecutor.AbortPolicy());
    }

    @Transactional(propagation = Propagation.NEVER)
    public String parse(VoiceParserRequest request) {
        Future<String> result;
        try { result = executor.submit(() -> client.parse(request)); }
        catch (RejectedExecutionException ex) { throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Voice processing is busy. Retry later.", 1L); }
        try { return result.get(timeoutMillis, TimeUnit.MILLISECONDS); }
        catch (TimeoutException ex) { result.cancel(true); throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "AI_TIMEOUT", "Voice provider timed out."); }
        catch (InterruptedException ex) {
            result.cancel(true); Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "VOICE_UNAVAILABLE", "Voice processing is unavailable.");
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof java.net.http.HttpTimeoutException)
                throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "AI_TIMEOUT", "Voice provider timed out.");
            if (ex.getCause() instanceof GroqHttpTransport.RateLimitException)
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Voice provider is busy. Retry later.", 5L);
            if (ex.getCause() instanceof UnavailableVoiceParserClient.VoiceUnavailableException)
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "VOICE_UNAVAILABLE", "Voice provider is not integrated yet.");
            throw providerError();
        }
    }
    public static ApiException providerError() { return new ApiException(HttpStatus.BAD_GATEWAY, "AI_PROVIDER_ERROR", "Voice provider returned an invalid result or failed."); }
    @jakarta.annotation.PreDestroy
    @Override public void close() { executor.shutdownNow(); }
}
