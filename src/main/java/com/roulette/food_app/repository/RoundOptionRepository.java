package com.roulette.food_app.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.roulette.food_app.entity.RoundOptionEntity;
import com.roulette.food_app.entity.RoundOptionId;

public interface RoundOptionRepository extends JpaRepository<RoundOptionEntity, RoundOptionId> {
}
