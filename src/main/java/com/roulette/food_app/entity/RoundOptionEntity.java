package com.roulette.food_app.entity;

import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * A restaurant as offered in one round, stored in {@code round_option}.
 *
 * <p>Copied from the group's list when the round opens, so that later edits only affect
 * future rounds (UC-009) and past results keep the name they were won under (UC-017).
 */
@Entity
@Table(name = "round_option")
public class RoundOptionEntity extends BaseEntity implements Persistable<RoundOptionId> {

    @EmbeddedId
    private RoundOptionId id;

    // The key above writes both columns; the associations add the foreign keys.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "round_id",
            insertable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_round_option_round"))
    private RoundEntity round;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "restaurant_id",
            insertable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_round_option_restaurant"))
    private RestaurantEntity restaurant;

    @Column(name = "restaurant_name", length = 100, nullable = false)
    private String restaurantName;

    protected RoundOptionEntity() {
    }

    /** Both the round and the restaurant must already be saved, because their IDs form the key. */
    public RoundOptionEntity(RoundEntity round, RestaurantEntity restaurant) {
        this.id = new RoundOptionId(round.getId(), restaurant.getId());
        this.round = round;
        this.restaurant = restaurant;
        this.restaurantName = restaurant.getName();
    }

    @Override
    public RoundOptionId getId() {
        return id;
    }

    /** The key is always set, so by default Spring Data would look each row up before inserting it. */
    @Override
    public boolean isNew() {
        return createdAt == null;
    }
}
