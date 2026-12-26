package com.roulette.food_app.entity;

import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * A group of people who decide on lunch together, stored in {@code lunch_group} (UC-004).
 *
 * <p>The required {@code owner_id} column guarantees exactly one owner, who alone may open
 * rounds (BR-01) and edit the restaurants (BR-12). The owner must also have a
 * {@link MembershipEntity}, because everything else looks only at memberships.
 */
@Entity
@Table(
        name = "lunch_group",
        uniqueConstraints = @UniqueConstraint(name = "uk_lunch_group_invite_code", columnNames = "invite_code"))
public class GroupEntity extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "name", length = 100, nullable = false)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, foreignKey = @ForeignKey(name = "fk_lunch_group_owner"))
    private UserEntity owner;

    @Column(name = "time_zone", length = 50, nullable = false)
    private String timeZone;

    /** Lets anyone who has it join (UC-005); {@code null} until the owner asks for an invite. */
    @Column(name = "invite_code", length = 32)
    private String inviteCode;

    protected GroupEntity() {
    }

    public GroupEntity(String name, String timeZone, UserEntity owner) {
        this.name = Objects.requireNonNull(name, "name cannot be null");
        this.timeZone = Objects.requireNonNull(timeZone, "timeZone cannot be null");
        this.owner = Objects.requireNonNull(owner, "owner cannot be null");
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public String getInviteCode() {
        return inviteCode;
    }

    public void setInviteCode(String inviteCode) {
        this.inviteCode = inviteCode;
    }

    public UserEntity getOwner() {
        return owner;
    }
}
