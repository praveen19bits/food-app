package com.roulette.food_app.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import jakarta.persistence.CheckConstraint;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

/**
 * A restaurant on one group's list, stored in {@code restaurant} (UC-009).
 *
 * <p>Removing a restaurant sets {@code removed_at} and keeps the row, because past rounds
 * still refer to it. Its opening hours and menu are only information for the members (BR-17),
 * and are loaded separately from the names, which voting needs (UC-011).
 */
@Entity
@Table(
        name = "restaurant",
        indexes = @Index(name = "ix_restaurant_group", columnList = "group_id"),
        check = @CheckConstraint(name = "ck_restaurant_rating", constraint = "rating BETWEEN 0 AND 5"))
public class RestaurantEntity extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_id", nullable = false, foreignKey = @ForeignKey(name = "fk_restaurant_group"))
    private GroupEntity group;

    @Column(name = "name", length = 100, nullable = false)
    private String name;

    @Column(name = "cuisine", length = 50)
    private String cuisine;

    @Column(name = "rating", precision = 2, scale = 1)
    private BigDecimal rating;

    @Column(name = "removed_at")
    private Instant removedAt;

    /** Closing time by opening time. A closing time before the opening time is after midnight. */
    @ElementCollection
    @CollectionTable(
            name = "opening_hours",
            joinColumns = @JoinColumn(name = "restaurant_id"),
            foreignKey = @ForeignKey(name = "fk_opening_hours_restaurant"))
    @Column(name = "closes_at", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Map<OpeningSlot, LocalTime> openingHours = new HashMap<>();

    @ElementCollection
    @CollectionTable(
            name = "menu_item",
            joinColumns = @JoinColumn(name = "restaurant_id"),
            foreignKey = @ForeignKey(name = "fk_menu_item_restaurant"))
    @OrderColumn(name = "position")
    @Column(name = "name", length = 100, nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private List<String> menu = new ArrayList<>();

    protected RestaurantEntity() {
    }

    public RestaurantEntity(GroupEntity group, String name) {
        this.group = Objects.requireNonNull(group, "group cannot be null");
        this.name = Objects.requireNonNull(name, "name cannot be null");
    }

    /**
     * Replaces everything the owner can edit. Rounds that are already open keep the old name.
     *
     * @param cuisine {@code null} if not entered
     * @param rating {@code null} if not rated
     */
    public void update(
            String name,
            String cuisine,
            BigDecimal rating,
            Map<OpeningSlot, LocalTime> openingHours,
            List<String> menu) {
        this.name = Objects.requireNonNull(name, "name cannot be null");
        this.cuisine = cuisine;
        this.rating = rating;
        // Changed in place: Hibernate then writes only the rows that differ.
        this.openingHours.keySet().retainAll(openingHours.keySet());
        this.openingHours.putAll(openingHours);
        if (!this.menu.equals(menu)) {
            this.menu.clear();
            this.menu.addAll(menu);
        }
    }

    public void remove(Instant now) {
        this.removedAt = now;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getCuisine() {
        return cuisine;
    }

    public BigDecimal getRating() {
        return rating;
    }

    public Map<OpeningSlot, LocalTime> getOpeningHours() {
        return openingHours;
    }

    public List<String> getMenu() {
        return menu;
    }
}
