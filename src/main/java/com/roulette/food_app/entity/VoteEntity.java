package com.roulette.food_app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinColumns;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * A member's current choice in a round, stored in {@code vote} (UC-019).
 *
 * <p>The primary key allows one vote per member per round (BR-05), and the foreign key to
 * {@link RoundOptionEntity} only a restaurant that the round offers.
 *
 * <p>Defines the table only. {@code VoteService} reads and writes it with SQL, because
 * inserting or changing a vote has to be a single statement.
 */
@Entity
@Table(
        name = "vote",
        // Live counts and the winner
        indexes = @Index(name = "ix_vote_round_restaurant", columnList = "round_id, restaurant_id"))
public class VoteEntity extends BaseEntity {

    @EmbeddedId
    private VoteId id;

    @Column(name = "restaurant_id", nullable = false)
    private Long restaurantId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumns(
            value = {
                @JoinColumn(name = "round_id", referencedColumnName = "round_id", insertable = false, updatable = false),
                @JoinColumn(
                        name = "restaurant_id",
                        referencedColumnName = "restaurant_id",
                        insertable = false,
                        updatable = false)
            },
            foreignKey = @ForeignKey(name = "fk_vote_option"))
    private RoundOptionEntity option;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            insertable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_vote_user"))
    private UserEntity user;

    protected VoteEntity() {
    }
}
