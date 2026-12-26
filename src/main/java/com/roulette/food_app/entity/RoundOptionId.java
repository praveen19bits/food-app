package com.roulette.food_app.entity;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Primary key of {@link RoundOptionEntity}: a restaurant is offered once per round. */
@Embeddable
public record RoundOptionId(
        @Column(name = "round_id") Long roundId,
        @Column(name = "restaurant_id") Long restaurantId) implements Serializable {
}
