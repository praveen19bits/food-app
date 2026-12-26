package com.roulette.food_app.entity;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Primary key of {@link MembershipEntity}: a user is in a group at most once. */
@Embeddable
public record MembershipId(
        @Column(name = "group_id") Long groupId,
        @Column(name = "user_id") Long userId) implements Serializable {
}
