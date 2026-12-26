package com.roulette.food_app.entity;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Primary key of {@link NotificationEntity}: a member is notified at most once per round (BR-11). */
@Embeddable
public record NotificationId(
        @Column(name = "round_id") Long roundId,
        @Column(name = "user_id") Long userId) implements Serializable {
}
