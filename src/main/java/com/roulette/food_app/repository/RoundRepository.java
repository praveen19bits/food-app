package com.roulette.food_app.repository;

import java.time.LocalDate;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.roulette.food_app.entity.RoundEntity;

public interface RoundRepository extends JpaRepository<RoundEntity, Long> {

    Optional<RoundEntity> findByGroupIdAndDate(Long groupId, LocalDate date);
}
