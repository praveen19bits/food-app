package com.roulette.food_app.service;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Measures the work that is waiting in the database (UC-045): open rounds, and notifications
 * that have not been sent yet. A backlog that keeps growing is the first sign that the jobs
 * can't keep up.
 *
 * <p>{@link BackgroundJobs} reads the numbers. If the gauges asked the database themselves, a
 * slow database would hold up all metrics just when they are needed. Every server reports the
 * same numbers, so a dashboard has to take their maximum, not their sum.
 */
@Component
public class BacklogMetrics {

    private record Backlog(double openRounds, double pendingNotifications, double oldestSeconds) {
    }

    private static final Backlog UNKNOWN = new Backlog(Double.NaN, Double.NaN, Double.NaN);

    private final JdbcClient jdbc;
    private volatile Backlog backlog = UNKNOWN;

    public BacklogMetrics(JdbcClient jdbc, MeterRegistry meters) {
        this.jdbc = jdbc;
        Gauge.builder("food.app.rounds.open", () -> backlog.openRounds())
                .description("Rounds that are open for votes")
                .register(meters);
        Gauge.builder("food.app.notifications.pending", () -> backlog.pendingNotifications())
                .description("Notifications that still have to be sent")
                .register(meters);
        Gauge.builder("food.app.notifications.overdue", () -> backlog.oldestSeconds())
                .description("How long the notification that is due longest has been waiting")
                .baseUnit("seconds")
                .register(meters);
    }

    /** Both queries are answered by indexes that contain only open rounds and pending notifications. */
    public void measure() {
        try {
            backlog = jdbc.sql("""
                            SELECT (SELECT count(*) FROM lunch_round WHERE status = 'OPEN'),
                                   count(*),
                                   greatest(coalesce(extract(epoch FROM now() - min(next_attempt_at)), 0), 0)
                            FROM notification WHERE status = 'PENDING'
                            """)
                    .query((row, rowNumber) -> new Backlog(row.getDouble(1), row.getDouble(2), row.getDouble(3)))
                    .single();
        } catch (RuntimeException e) {
            // A gap in the graph is honest; repeating the last number would look like all is well.
            backlog = UNKNOWN;
            throw e;
        }
    }
}
