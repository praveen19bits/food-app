package com.roulette.food_app.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stands in for a push provider, which the PRD leaves for later (section 10). Members see
 * their messages in the app, where {@link NotificationService#inbox} shows what was sent.
 */
@Component
public class SimulatedNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(SimulatedNotificationSender.class);

    @Override
    public void send(long roundId, long userId, String message) {
        log.debug("Notified user {} about round {}: {}", userId, roundId, message);
    }
}
