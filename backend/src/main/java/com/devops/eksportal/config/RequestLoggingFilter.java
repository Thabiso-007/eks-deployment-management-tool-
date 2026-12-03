package com.devops.eksportal.config;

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

import java.io.IOException;
import java.util.UUID;

/**
 * One structured access-log line per request, with a request id and the acting developer in the MDC
 * so container logs in CloudWatch can be correlated with audit lines.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RequestLoggingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger("com.devops.eksportal.request");
    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String requestId = sanitize(request.getHeader("X-Request-Id"), 64,
                UUID.randomUUID().toString().substring(0, 8));
        String actor = sanitize(firstNonBlank(request.getHeader("X-Actor"),
                request.getHeader("X-Developer")), 64, "developer");

        MDC.put("requestId", requestId);
        MDC.put("actor", actor);
        response.setHeader("X-Request-Id", requestId);

        long startedAt = System.nanoTime();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long durationMs = (System.nanoTime() - startedAt) / 1_000_000;
            String query = request.getQueryString();
            String target = request.getRequestURI() + (query != null ? "?" + query : "");

            if (request.getRequestURI().startsWith("/actuator")) {
                log.debug("{} {} -> {} ({} ms)", request.getMethod(), target, response.getStatus(), durationMs);
            } else {
                log.info("{} {} -> {} ({} ms)", request.getMethod(), target, response.getStatus(), durationMs);
            }

            if (response.getStatus() >= 500) {
                audit.warn("request-failed method={} path={} status={} durationMs={}",
                        request.getMethod(), request.getRequestURI(), response.getStatus(), durationMs);
            }

            MDC.remove("requestId");
            MDC.remove("actor");
        }
    }

    private String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second;
    }

    private String sanitize(String value, int maxLength, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String cleaned = value.replaceAll("[^A-Za-z0-9._@-]", "_");
        return cleaned.length() > maxLength ? cleaned.substring(0, maxLength) : cleaned;
    }
}
