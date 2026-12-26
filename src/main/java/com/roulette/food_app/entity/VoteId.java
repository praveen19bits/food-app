package com.roulette.food_app.entity;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Primary key of {@link VoteEntity}: a member has at most one vote per round (BR-05). */
@Embeddable
public record VoteId(
        @Column(name = "round_id") Long roundId,
        @Column(name = "user_id") Long userId) implements Serializable {
}
