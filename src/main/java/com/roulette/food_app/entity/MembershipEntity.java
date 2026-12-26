package com.roulette.food_app.entity;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.springframework.data.domain.Persistable;

/**
 * A user's place in a group, stored in {@code membership}. The group's owner has one too.
 *
 * <p>The primary key is the pair of group and user, so nobody can be in a group twice.
 */
@Entity
@Table(name = "membership", indexes = @Index(name = "ix_membership_user", columnList = "user_id"))
public class MembershipEntity extends BaseEntity implements Persistable<MembershipId> {

    @EmbeddedId
    private MembershipId id;

    // The key above writes both columns; the associations add the foreign keys and joins.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "group_id",
            insertable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_membership_group"))
    private GroupEntity group;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            insertable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_membership_user"))
    private UserEntity user;

    protected MembershipEntity() {
    }

    /** Both the group and the user must already be saved, because their IDs form the key. */
    public MembershipEntity(GroupEntity group, UserEntity user) {
        this.id = new MembershipId(group.getId(), user.getId());
        this.group = group;
        this.user = user;
    }

    @Override
    public MembershipId getId() {
        return id;
    }

    /**
     * Tells Spring Data to insert a membership that was never saved. The key is always set, so
     * by default it would look the row up first and silently overwrite an existing one.
     */
    @Override
    public boolean isNew() {
        return createdAt == null;
    }
}
