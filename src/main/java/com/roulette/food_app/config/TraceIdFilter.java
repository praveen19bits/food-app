package com.roulette.food_app.config;

import java.io.IOException;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Tells the caller the ID of the request's trace, so that an operator can look up exactly that
 * request (UC-047). The same ID is in the log lines of the request.
 *
 * <p>Runs right after the filter that starts the trace, and before Spring Security, so that
 * rejected requests have the header too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class TraceIdFilter extends OncePerRequestFilter {

    static final String HEADER_NAME = "X-Trace-Id";

    private final ObjectProvider<Tracer> tracer;

    public TraceIdFilter(ObjectProvider<Tracer> tracer) {
        this.tracer = tracer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Span span = tracer.stream().findFirst().map(Tracer::currentSpan).orElse(null);
        if (span != null) {
            response.setHeader(HEADER_NAME, span.context().traceId());
        }
        chain.doFilter(request, response);
    }
}
