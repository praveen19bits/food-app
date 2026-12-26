package com.roulette.food_app.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.roulette.food_app.entity.RestaurantEntity;

public interface RestaurantRepository extends JpaRepository<RestaurantEntity, Long> {

    /** Returns the restaurants currently on the group's list, in the order they were added. */
    List<RestaurantEntity> findByGroupIdAndRemovedAtIsNullOrderById(Long groupId);

    Optional<RestaurantEntity> findByIdAndGroupIdAndRemovedAtIsNull(Long id, Long groupId);

    /** Returns the round's restaurants, including any that were removed from the list since. */
    @Query("SELECT o.restaurant FROM RoundOptionEntity o WHERE o.id.roundId = :roundId ORDER BY o.id.restaurantId")
    List<RestaurantEntity> findOfferedInRound(Long roundId);
}
