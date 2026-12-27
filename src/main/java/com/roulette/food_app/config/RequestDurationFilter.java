package com.roulette.food_app.config;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Measures the total time of a request: the wait for a thread of Tomcat plus the processing
 * (UC-045). This is close to what the user waits, apart from the network. The normal metric of
 * Spring, {@code http.server.requests}, has only the processing.
 *
 * <p>Runs before all other filters, so that their time is included.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestDurationFilter extends OncePerRequestFilter
        implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

    private final Timer duration;

    public RequestDurationFilter(MeterRegistry meters) {
        duration = Timer.builder("food.app.requests.duration")
                .description("Time of a request, including the wait for a free thread of Tomcat")
                .register(meters);
    }

    @Override
    public void customize(TomcatServletWebServerFactory factory) {
        factory.setProtocol(QueueTimingProtocol.class.getName());
    }

    /** Leaves out the same requests as {@link ObservationConfig}, so that the two can be compared. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long queuedAt = QueueTimingProtocol.takeQueuedAt();
        try {
            chain.doFilter(request, response);
        } finally {
            duration.record(System.nanoTime() - queuedAt, TimeUnit.NANOSECONDS);
        }
    }
}
