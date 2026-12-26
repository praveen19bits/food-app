package com.roulette.food_app.service;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import com.roulette.food_app.entity.OpeningSlot;

/**
 * What an owner enters about a restaurant, already validated.
 *
 * @param cuisine {@code null} if not entered
 * @param rating {@code null} if not rated
 * @param openingHours closing time by opening time
 */
public record RestaurantCmd(
        String name, String cuisine, BigDecimal rating, Map<OpeningSlot, LocalTime> openingHours, List<String> menu) {
}
