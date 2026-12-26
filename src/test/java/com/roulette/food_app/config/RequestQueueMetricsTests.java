package com.roulette.food_app.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.apache.catalina.connector.Connector;
import org.apache.tomcat.util.threads.TaskQueue;
import org.apache.tomcat.util.threads.ThreadPoolExecutor;
import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class RequestQueueMetricsTests {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final Connector connector = new Connector();

    @Test
    void requestsThatWaitForAThreadAreCounted() {
        new RequestQueueMetrics(meters).customize(connector);
        CountDownLatch answered = new CountDownLatch(1);
        ThreadPoolExecutor threads = new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, new TaskQueue());
        try {
            connector.getProtocolHandler().setExecutor(threads);
            for (int request = 0; request < 3; request++) {
                threads.execute(() -> {
                    try {
                        answered.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }

            assertThat(queued()).isEqualTo(2);
        } finally {
            answered.countDown();
            threads.shutdownNow();
        }
    }

    @Test
    void nothingIsReportedBeforeTomcatRuns() {
        new RequestQueueMetrics(meters).customize(connector);

        assertThat(queued()).isNaN();
    }

    private double queued() {
        return meters.get("food.app.requests.queued").gauge().value();
    }
}
