package com.roulette.food_app.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.roulette.food_app.entity.GroupEntity;

public interface GroupRepository extends JpaRepository<GroupEntity, Long> {
}
