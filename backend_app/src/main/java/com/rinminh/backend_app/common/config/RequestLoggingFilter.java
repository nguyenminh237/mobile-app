package com.rinminh.backend_app.common.config;

import java.io.IOException;
import java.util.UUID;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(RequestLoggingFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                  FilterChain chain) throws ServletException, IOException {
        long started = System.nanoTime();
        MDC.put("traceId", UUID.randomUUID().toString());
        response.setHeader("X-Trace-Id", MDC.get("traceId"));
        try {
            chain.doFilter(request, response);
        } finally {
            // No URL, query, headers or body: these may contain credentials or personal data.
            LOG.info("HTTP method={} status={} durationMs={}", request.getMethod(),
                    response.getStatus(), (System.nanoTime() - started) / 1_000_000);
            MDC.remove("traceId");
        }
    }
}
