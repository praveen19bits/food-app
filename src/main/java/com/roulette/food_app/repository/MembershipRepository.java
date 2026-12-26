package com.roulette.food_app.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.roulette.food_app.entity.MembershipEntity;
import com.roulette.food_app.entity.MembershipId;

public interface MembershipRepository extends JpaRepository<MembershipEntity, MembershipId> {

    /**
     * Tells whether the user with this email is in the group. Also {@code false} when the
     * group does not exist.
     *
     * @param email normalized email, as stored
     */
    boolean existsByIdGroupIdAndUserEmail(Long groupId, String email);
}
