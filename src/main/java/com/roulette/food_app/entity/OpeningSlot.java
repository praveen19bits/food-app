package com.roulette.food_app.entity;

import java.io.Serializable;
import java.time.LocalTime;

import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * When a restaurant opens. Two slots on one day mean that it opens twice, e.g. for lunch and dinner.
 *
 * @param dayOfWeek 1 (Monday) to 7 (Sunday)
 */
@Embeddable
public record OpeningSlot(
        @Column(
                        name = "day_of_week",
                        check = @CheckConstraint(
                                name = "ck_opening_hours_day",
                                constraint = "day_of_week BETWEEN 1 AND 7"))
                short dayOfWeek,
        @Column(name = "opens_at") LocalTime opensAt) implements Serializable {
}
