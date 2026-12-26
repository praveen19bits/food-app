package com.roulette.food_app.config;

import java.util.concurrent.ThreadPoolExecutor;

import org.apache.catalina.connector.Connector;
import org.springframework.boot.tomcat.TomcatConnectorCustomizer;
import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Measures how many requests are waiting because all threads of Tomcat are busy (UC-045).
 * Tomcat's own metrics don't tell: they count a waiting request as an open connection, like one
 * that is only kept open for later. The time spent waiting is missing from the request latency
 * too, as that starts when a thread takes the request.
 */
@Component
public class RequestQueueMetrics implements TomcatConnectorCustomizer {

    private final MeterRegistry meters;

    public RequestQueueMetrics(MeterRegistry meters) {
        this.meters = meters;
    }

    @Override
    public void customize(Connector connector) {
        Gauge.builder("food.app.requests.queued", connector, RequestQueueMetrics::queued)
                .description("Requests that wait for a free thread of Tomcat")
                .strongReference(true)
                .register(meters);
    }

    /** The thread pool exists only while the connector runs, so it is looked up every time. */
    private static double queued(Connector connector) {
        return switch (connector.getProtocolHandler().getExecutor()) {
            case ThreadPoolExecutor pool -> pool.getQueue().size();
            case org.apache.tomcat.util.threads.ThreadPoolExecutor pool -> pool.getQueue().size();
            case null, default -> Double.NaN;
        };
    }
}
