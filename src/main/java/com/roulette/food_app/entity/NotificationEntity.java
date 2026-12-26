package com.roulette.food_app.entity;

import java.time.Instant;

import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * The message that tells one member a round's result, stored in {@code notification} (UC-030).
 *
 * <p>{@code PENDING} rows are sent at {@code next_attempt_at}. They end as {@code SENT}, or
 * as {@code FAILED} after the last attempt, where they wait for an operator (UC-032). The
 * text is not stored, because it follows from the round.
 *
 * <p>Defines the table only. {@code NotificationService} reads and writes it with SQL, in
 * batches that are too large for entities.
 */
@Entity
@Table(
        name = "notification",
        // The next messages to send
        indexes = @Index(
                name = "ix_notification_pending",
                columnList = "next_attempt_at",
                options = "WHERE status = 'PENDING'"),
        check = {
            @CheckConstraint(
                    name = "ck_notification_status",
                    constraint = "status IN ('PENDING', 'SENT', 'FAILED')"),
            @CheckConstraint(name = "ck_notification_attempts", constraint = "attempts >= 0")
        })
public class NotificationEntity extends BaseEntity {

    @EmbeddedId
    private NotificationId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "round_id",
            insertable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_notification_round"))
    private RoundEntity round;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            insertable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_notification_user"))
    private UserEntity user;

    @Column(name = "status", length = 20, nullable = false)
    private String status;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_error", columnDefinition = "text")
    private String lastError;

    protected NotificationEntity() {
    }
}
