package com.roulette.food_app.service;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.roulette.food_app.entity.RestaurantEntity;

/**
 * Everything members can see about a restaurant (UC-010).
 *
 * @param cuisine {@code null} if the owner entered none
 * @param rating {@code null} if the owner entered none
 * @param openToday today's opening hours in the group's time zone; empty if closed or not entered
 */
public record RestaurantDetails(
        long id,
        String name,
        String cuisine,
        BigDecimal rating,
        List<Hours> openToday,
        List<WeeklyHours> openingHours,
        List<String> menu) {

    public record Hours(
            @JsonFormat(pattern = "HH:mm") LocalTime opensAt, @JsonFormat(pattern = "HH:mm") LocalTime closesAt) {
    }

    /** @param dayOfWeek 1 (Monday) to 7 (Sunday) */
    public record WeeklyHours(
            int dayOfWeek,
            @JsonFormat(pattern = "HH:mm") LocalTime opensAt,
            @JsonFormat(pattern = "HH:mm") LocalTime closesAt) {
    }

    /** @param today the current day of the week in the group's time zone, 1 (Monday) to 7 (Sunday) */
    static RestaurantDetails from(RestaurantEntity restaurant, int today) {
        List<WeeklyHours> week = restaurant.getOpeningHours().entrySet().stream()
                .map(entry -> new WeeklyHours(entry.getKey().dayOfWeek(), entry.getKey().opensAt(), entry.getValue()))
                .sorted(Comparator.comparingInt(WeeklyHours::dayOfWeek).thenComparing(WeeklyHours::opensAt))
                .toList();
        return new RestaurantDetails(
                restaurant.getId(),
                restaurant.getName(),
                restaurant.getCuisine(),
                restaurant.getRating(),
                week.stream()
                        .filter(hours -> hours.dayOfWeek() == today)
                        .map(hours -> new Hours(hours.opensAt(), hours.closesAt()))
                        .toList(),
                week,
                List.copyOf(restaurant.getMenu()));
    }
}
