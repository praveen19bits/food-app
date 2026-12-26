package com.roulette.food_app.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.roulette.food_app.entity.PhotoEntity;

public interface PhotoRepository extends JpaRepository<PhotoEntity, Long> {

    /** Returns the round's available photos, newest first, with their uploaders. */
    @EntityGraph(attributePaths = "user")
    List<PhotoEntity> findByRoundIdAndRemovedAtIsNullAndIdLessThanOrderByIdDesc(Long roundId, long before, Limit limit);

    boolean existsByRoundIdAndRemovedAtIsNotNull(Long roundId);

    Optional<PhotoEntity> findByIdAndRemovedAtIsNull(Long id);

    List<PhotoEntity> findByRemovedAtIsNullAndCreatedAtBeforeOrderByCreatedAt(Instant createdBefore, Limit limit);
}
