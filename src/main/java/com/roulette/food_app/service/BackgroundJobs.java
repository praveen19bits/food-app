package com.roulette.food_app.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Does what nobody asks for: closes rounds on time (UC-013), notifies members (UC-030),
 * removes old photos (UC-037) and measures the work that is waiting (UC-045).
 *
 * <p>Runs on every server. The jobs lock what they work on, so servers don't get in each
 * other's way, and the work goes on if one of them stops.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.jobs.enabled", matchIfMissing = true)
public class BackgroundJobs {

    private static final Logger log = LoggerFactory.getLogger(BackgroundJobs.class);

    private final RoundCloser closer;
    private final NotificationService notificationService;
    private final PhotoService photoService;
    private final BacklogMetrics backlogMetrics;

    public BackgroundJobs(
            RoundCloser closer,
            NotificationService notificationService,
            PhotoService photoService,
            BacklogMetrics backlogMetrics) {
        this.closer = closer;
        this.notificationService = notificationService;
        this.photoService = photoService;
        this.backlogMetrics = backlogMetrics;
    }

    @Scheduled(fixedDelayString = "1s")
    void closeDueRounds() {
        for (long roundId : closer.findDue()) {
            try {
                closer.closeIfDue(roundId);
            } catch (RuntimeException e) {
                // One round that can't be closed must not keep the others open.
                log.error("Could not close round {}", roundId, e);
            }
        }
    }

    @Scheduled(fixedDelayString = "1s")
    void queueNotifications() {
        notificationService.queueForClosedRounds();
    }

    /** Separate from queueing, so that the first members don't wait until the last one is queued. */
    @Scheduled(fixedDelayString = "1s")
    void sendNotifications() {
        notificationService.sendDue();
    }

    @Scheduled(initialDelayString = "1m", fixedDelayString = "1h")
    void removeExpiredPhotos() {
        photoService.removeExpired();
    }

    /** As often as metrics are sent. */
    @Scheduled(fixedDelayString = "15s")
    void measureBacklog() {
        backlogMetrics.measure();
    }
}
