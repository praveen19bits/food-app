package com.roulette.food_app.service;

import java.time.Instant;

/** A result that a member was notified of. */
public record NotificationResult(long roundId, long groupId, String groupName, String message, Instant closedAt) {
}
