package com.roulette.food_app.entity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * One lunch decision of a group on one day, stored in {@code lunch_round} (UC-012).
 *
 * <p>The unique key on group and date guarantees at most one round per day (BR-02). A closed
 * round without a winner is one that nobody voted in: "No decision today" (BR-10).
 *
 * <p>This class only creates rounds. They are closed with SQL, because that has to lock the
 * row against votes; see {@code RoundCloser}.
 */
@Entity
@Table(
        name = "lunch_round",
        uniqueConstraints =
                @UniqueConstraint(name = "uk_lunch_round_group_date", columnNames = {"group_id", "round_date"}),
        indexes = {
            // Rounds that are due to close
            @Index(name = "ix_lunch_round_due", columnList = "closes_at", options = "WHERE status = 'OPEN'"),
            // Closed rounds whose members still have to be notified
            @Index(
                    name = "ix_lunch_round_unqueued",
                    columnList = "closed_at",
                    options = "WHERE status = 'CLOSED' AND notifications_queued_at IS NULL")
        },
        check = {
            @CheckConstraint(name = "ck_lunch_round_status", constraint = "status IN ('OPEN', 'CLOSED')"),
            @CheckConstraint(
                    name = "ck_lunch_round_closed",
                    constraint = "(status = 'OPEN' AND closed_at IS NULL AND winner_restaurant_id IS NULL"
                            + " AND notifications_queued_at IS NULL)"
                            + " OR (status = 'CLOSED' AND closed_at IS NOT NULL)")
        })
public class RoundEntity extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_id", nullable = false, foreignKey = @ForeignKey(name = "fk_lunch_round_group"))
    private GroupEntity group;

    /** The day in the group's time zone, which can differ from the server's. */
    @Column(name = "round_date", nullable = false)
    private LocalDate date;

    @Column(name = "title", length = 100)
    private String title;

    @Column(name = "closes_at", nullable = false)
    private Instant closesAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20, nullable = false)
    private RoundStatus status;

    @Column(name = "closed_at")
    private Instant closedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "winner_restaurant_id", foreignKey = @ForeignKey(name = "fk_lunch_round_winner"))
    private RestaurantEntity winner;

    /** Set once every member has a notification row (UC-030). */
    @Column(name = "notifications_queued_at")
    private Instant notificationsQueuedAt;

    protected RoundEntity() {
    }

    /** @param title {@code null} for none */
    public RoundEntity(GroupEntity group, LocalDate date, String title, Instant closesAt) {
        this.group = Objects.requireNonNull(group, "group cannot be null");
        this.date = Objects.requireNonNull(date, "date cannot be null");
        this.title = title;
        this.closesAt = Objects.requireNonNull(closesAt, "closesAt cannot be null");
        this.status = RoundStatus.OPEN;
    }

    public Long getId() {
        return id;
    }

    public GroupEntity getGroup() {
        return group;
    }

    public LocalDate getDate() {
        return date;
    }

    public Instant getClosesAt() {
        return closesAt;
    }

    public RoundStatus getStatus() {
        return status;
    }
}
