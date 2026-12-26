package com.roulette.food_app.entity;

import java.time.Instant;
import java.util.Objects;

import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * A member's lunch photo in a round, stored in {@code photo} (UC-033).
 *
 * <p>Holds the names of the two files in the photo storage, not the files. The row outlives
 * them: after 90 days it is what tells "photos were removed" from "there never were any"
 * (UC-037).
 */
@Entity
@Table(
        name = "photo",
        indexes = {
            // A round's feed
            @Index(name = "ix_photo_round", columnList = "round_id, created_at DESC"),
            // The 90-day job
            @Index(name = "ix_photo_retention", columnList = "created_at", options = "WHERE removed_at IS NULL")
        },
        check = {
            @CheckConstraint(
                    name = "ck_photo_content_type",
                    constraint = "content_type IN ('image/jpeg', 'image/png')"),
            @CheckConstraint(name = "ck_photo_size", constraint = "size_bytes BETWEEN 1 AND 10485760"),
            @CheckConstraint(
                    name = "ck_photo_removed",
                    constraint = "(removed_at IS NULL AND object_key IS NOT NULL AND preview_key IS NOT NULL)"
                            + " OR (removed_at IS NOT NULL AND object_key IS NULL AND preview_key IS NULL)")
        })
public class PhotoEntity extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "round_id", nullable = false, foreignKey = @ForeignKey(name = "fk_photo_round"))
    private RoundEntity round;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, foreignKey = @ForeignKey(name = "fk_photo_user"))
    private UserEntity user;

    @Column(name = "object_key", columnDefinition = "text")
    private String objectKey;

    @Column(name = "preview_key", columnDefinition = "text")
    private String previewKey;

    @Column(name = "content_type", length = 20, nullable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private int sizeBytes;

    @Column(name = "removed_at")
    private Instant removedAt;

    protected PhotoEntity() {
    }

    public PhotoEntity(
            RoundEntity round, UserEntity user, String objectKey, String previewKey, String contentType, int sizeBytes) {
        this.round = Objects.requireNonNull(round, "round cannot be null");
        this.user = Objects.requireNonNull(user, "user cannot be null");
        this.objectKey = Objects.requireNonNull(objectKey, "objectKey cannot be null");
        this.previewKey = Objects.requireNonNull(previewKey, "previewKey cannot be null");
        this.contentType = Objects.requireNonNull(contentType, "contentType cannot be null");
        this.sizeBytes = sizeBytes;
    }

    /** Records that both files have been deleted from the storage. */
    public void markRemoved(Instant now) {
        this.objectKey = null;
        this.previewKey = null;
        this.removedAt = now;
    }

    public Long getId() {
        return id;
    }

    public RoundEntity getRound() {
        return round;
    }

    public UserEntity getUser() {
        return user;
    }

    public String getObjectKey() {
        return objectKey;
    }

    public String getPreviewKey() {
        return previewKey;
    }

    public String getContentType() {
        return contentType;
    }
}
